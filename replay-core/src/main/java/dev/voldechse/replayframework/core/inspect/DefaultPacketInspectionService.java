package dev.voldechse.replayframework.core.inspect;

import dev.voldechse.replayframework.api.failure.FeatureUnavailableException;
import dev.voldechse.replayframework.core.failure.FailureTranslator;
import dev.voldechse.replayframework.adapter.PacketDescriptor;
import dev.voldechse.replayframework.adapter.ReplayAdapter;
import dev.voldechse.replayframework.adapter.inspect.PacketInspector;
import dev.voldechse.replayframework.api.diagnostics.inspect.InspectionOverview;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketInspection;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketInspectionService;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.replay.ReplayCompatibility;
import dev.voldechse.replayframework.core.artifact.ReplayArtifactReader;
import dev.voldechse.replayframework.core.port.ReplayRepository;
import dev.voldechse.replayframework.core.replay.CompatibilityCheck;
import dev.voldechse.replayframework.format.PacketPhase;
import dev.voldechse.replayframework.format.ReplayFeatures;
import dev.voldechse.replayframework.format.diagnostics.RecordingDiagnostics;
import dev.voldechse.replayframework.format.diagnostics.RecordingDiagnosticsCodec;
import dev.voldechse.replayframework.format.index.ReplayIndexReader;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.segment.ReplaySegmentReader;
import dev.voldechse.replayframework.format.track.TrackNames;
import dev.voldechse.replayframework.format.track.TrackSpec;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Opens inspections of stored replays. Each keeps its own temporary directory
 * and a few decoded segments in memory, so only a limited number is open at a
 * time.
 */
public final class DefaultPacketInspectionService implements PacketInspectionService, AutoCloseable {

    /** Most inspections open at once. */
    public static final int MAX_OPEN = 4;

    private static final System.Logger LOGGER = System.getLogger(DefaultPacketInspectionService.class.getName());
    private static final String PREFIX = "play.clientbound.";

    private final boolean enabled;
    private final ReplayArtifactReader reader;
    private final ReplayAdapter adapter;
    private final ReplayIndexReader indexReader = new ReplayIndexReader();
    private final ReplaySegmentReader segmentReader = new ReplaySegmentReader();
    private final Path workDirectory;
    private final Executor executor;
    private final AtomicInteger openCount = new AtomicInteger();
    private final Set<DefaultPacketInspection> open = ConcurrentHashMap.newKeySet();
    private final ReplayRepository replays;
    private volatile boolean closed;

    /**
     * Creates the service.
     *
     * @param enabled whether the configuration allows inspections
     * @param reader reads published replays
     * @param replays the replay catalog, which knows each replay's manifest digest
     * @param adapter the active adapter, which decodes packets of its replays
     * @param workDirectory private directory for temporary files
     * @param executor executor for file work and decoding
     */
    public DefaultPacketInspectionService(
            boolean enabled,
            ReplayArtifactReader reader,
            ReplayRepository replays,
            ReplayAdapter adapter,
            Path workDirectory,
            Executor executor) {
        this.enabled = enabled;
        this.reader = Objects.requireNonNull(reader, "reader");
        this.replays = Objects.requireNonNull(replays, "replays");
        this.adapter = Objects.requireNonNull(adapter, "adapter");
        this.workDirectory = Objects.requireNonNull(workDirectory, "workDirectory").toAbsolutePath().normalize();
        this.executor = Objects.requireNonNull(executor, "executor");
    }

    @Override
    public boolean enabled() {
        return enabled;
    }

    @Override
    public CompletionStage<PacketInspection> open(ReplayId replayId) {
        Objects.requireNonNull(replayId, "replayId");
        if (!enabled) {
            return CompletableFuture.failedFuture(new FeatureUnavailableException(
                    "packet inspection is switched off (diagnostics.inspector.enabled)"));
        }
        if (closed) {
            return CompletableFuture.failedFuture(new FeatureUnavailableException("packet inspection is shut down"));
        }
        if (openCount.incrementAndGet() > MAX_OPEN) {
            openCount.decrementAndGet();
            return CompletableFuture.failedFuture(new FeatureUnavailableException(
                    MAX_OPEN + " inspections are open already"));
        }
        CompletionStage<PacketInspection> opening;
        try {
            opening = ReplayArtifactReader.catalogDigest(replays, replayId)
                    .thenCompose(digest -> reader.openVerified(replayId, digest))
                    .thenCompose(replay -> CompletableFuture.supplyAsync(this::createDirectory, executor)
                            .thenCompose(directory -> diagnostics(replay, directory)
                                    .thenApply(diagnostics -> inspection(replay, directory, diagnostics))));
        } catch (RuntimeException failure) {
            opening = CompletableFuture.failedFuture(failure);
        }
        return FailureTranslator.translated(replayId, opening).whenComplete((inspection, failure) -> {
            if (failure != null) {
                openCount.decrementAndGet();
            }
        });
    }

    /** Closes every open inspection. */
    @Override
    public void close() {
        closed = true;
        List.copyOf(open).forEach(DefaultPacketInspection::close);
    }

    private PacketInspection inspection(
            ReplayArtifactReader.VerifiedReplay replay,
            Path directory,
            Optional<RecordingDiagnostics> diagnostics) {
        ReplayManifest manifest = replay.manifest();
        Optional<String> unavailable = unavailable(manifest);
        Map<Integer, String> names = new TreeMap<>();
        Map<Integer, String> dispositions = new TreeMap<>();
        Map<Integer, String> trackNames = TrackNames.of(manifest.tracks());
        // The adapter's table describes the recording only when both match.
        if (unavailable.isEmpty()) {
            for (PacketDescriptor packet : adapter.packetRegistry().descriptors()) {
                if (packet.phase() == PacketPhase.PLAY
                        && packet.direction() == PacketDescriptor.Direction.CLIENTBOUND) {
                    names.put(packet.packetId(), shortName(packet.typeName()));
                    dispositions.put(packet.packetId(), packet.disposition().name());
                }
            }
        }
        diagnostics.map(RecordingDiagnostics::packets).ifPresent(packets -> packets.forEach(packet -> {
            names.put(packet.id(), shortName(packet.name()));
            if (packet.disposition() != null) {
                dispositions.put(packet.id(), packet.disposition());
            }
        }));
        Optional<PacketInspector> inspector = unavailable.isEmpty() ? adapter.packetInspector() : Optional.empty();
        InspectionOverview overview = new InspectionOverview(
                replay.replayId(),
                manifest.durationNanos(),
                manifest.tracks().stream()
                        .sorted(Comparator.comparingInt((TrackSpec track) -> track.id().value()))
                        .map(track -> new InspectionOverview.InspectedTrack(
                                track.id().value(),
                                track.type().value(),
                                switch (track) {
                                    case dev.voldechse.replayframework.format.track.WorldTrack world ->
                                            java.util.Optional.of(world.world());
                                    case dev.voldechse.replayframework.format.track.BlockStateTrack blocks ->
                                            java.util.Optional.of(blocks.world());
                                    default -> java.util.Optional.empty();
                                },
                                trackNames.get(track.id().value()),
                                (int) manifest.files(track).stream()
                                        .filter(file -> file.type() == ReplayManifest.ArtifactType.SEGMENT)
                                        .count()))
                        .toList(),
                names.entrySet().stream()
                        .map(entry -> new InspectionOverview.PacketType(entry.getKey(), entry.getValue()))
                        .toList(),
                unavailable);
        DefaultPacketInspection inspection = new DefaultPacketInspection(
                replay, overview, names, dispositions, inspector, reader, indexReader, segmentReader,
                directory, executor, this::released);
        open.add(inspection);
        if (closed) {
            inspection.close();
        }
        return inspection;
    }

    private void released(DefaultPacketInspection inspection) {
        if (open.remove(inspection)) {
            openCount.decrementAndGet();
        }
    }

    /** Why packets of this replay show no fields on this server, if they do not. */
    private Optional<String> unavailable(ReplayManifest manifest) {
        ReplayCompatibility compatibility = CompatibilityCheck.of(manifest, adapter.descriptor());
        if (!compatibility.playable()) {
            return Optional.of("this server cannot decode the replay: it was recorded with "
                    + manifest.adapterId() + ", protocol " + manifest.protocolVersion()
                    + ", and the active adapter is " + adapter.descriptor().adapterId()
                    + ", protocol " + adapter.descriptor().protocolVersion());
        }
        return adapter.packetInspector().isPresent()
                ? Optional.empty()
                : Optional.of("the active adapter cannot decode packets");
    }

    /** The recording diagnostics name the packets; without them the inspection works too. */
    private CompletionStage<Optional<RecordingDiagnostics>> diagnostics(
            ReplayArtifactReader.VerifiedReplay replay, Path directory) {
        Optional<ReplayManifest.ArtifactFile> file = replay.manifest()
                .featureFiles(ReplayFeatures.DIAGNOSTICS).stream()
                .filter(candidate -> candidate.path().equals(RecordingDiagnostics.PATH))
                .findFirst();
        if (file.isEmpty()) {
            return CompletableFuture.completedFuture(Optional.empty());
        }
        return reader.fetchVerified(replay, file.get(), directory.resolve("diagnostics.json"))
                .thenApplyAsync(path -> {
                    try {
                        return Optional.of(new RecordingDiagnosticsCodec().read(path));
                    } catch (IOException exception) {
                        throw new UncheckedIOException(exception);
                    }
                }, executor)
                .exceptionally(failure -> {
                    LOGGER.log(System.Logger.Level.WARNING,
                            "inspecting without recording diagnostics: " + replay.replayId(), failure);
                    return Optional.empty();
                });
    }

    private Path createDirectory() {
        try {
            Files.createDirectories(workDirectory);
            return Files.createTempDirectory(workDirectory, "inspect-");
        } catch (IOException exception) {
            throw new UncheckedIOException("the inspection workspace cannot be prepared", exception);
        }
    }

    private static String shortName(String name) {
        return name.startsWith(PREFIX) ? name.substring(PREFIX.length()) : name;
    }
}
