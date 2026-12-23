package dev.voldechse.replayframework.core.inspect;

import dev.voldechse.replayframework.adapter.ReplayAdapter;
import dev.voldechse.replayframework.adapter.inspect.PacketInspector;
import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.api.diagnostics.inspect.InspectionOverview;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketInspection;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketInspectionService;
import dev.voldechse.replayframework.api.failure.FeatureUnavailableException;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.replay.ReplayCompatibility;
import dev.voldechse.replayframework.core.artifact.ReplayArtifactReader;
import dev.voldechse.replayframework.core.async.Background;
import dev.voldechse.replayframework.core.reading.ReplayOpener;
import dev.voldechse.replayframework.core.reading.StoredReplay;
import dev.voldechse.replayframework.core.replay.CompatibilityCheck;
import dev.voldechse.replayframework.core.replay.removal.LocalReplayData;
import dev.voldechse.replayframework.format.PacketPhase;
import dev.voldechse.replayframework.format.ReplayFeatures;
import dev.voldechse.replayframework.format.diagnostics.RecordingDiagnostics;
import dev.voldechse.replayframework.format.diagnostics.RecordingDiagnosticsCodec;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.track.TrackSpec;
import dev.voldechse.replayframework.format.track.type.TrackNames;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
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
import java.util.stream.Collectors;

/**
 * Opens inspections of stored replays. Each keeps a few decoded segments in
 * memory, so only a limited number is open at a time.
 */
public final class DefaultPacketInspectionService
        implements PacketInspectionService, LocalReplayData, AutoCloseable {

    /** Most inspections open at once. */
    public static final int MAX_OPEN = 4;

    private static final System.Logger LOGGER = System.getLogger(DefaultPacketInspectionService.class.getName());
    private static final String PREFIX = "play.clientbound.";

    private final boolean enabled;
    private final ReplayOpener opener;
    private final ReplayArtifactReader artifacts;
    private final ReplayAdapter adapter;
    private final Executor executor;
    private final AtomicInteger openCount = new AtomicInteger();
    private final Set<DefaultPacketInspection> open = ConcurrentHashMap.newKeySet();
    private volatile boolean closed;

    /**
     * Creates the service.
     *
     * @param enabled whether the configuration allows inspections
     * @param opener opens the replays
     * @param artifacts reads the recording diagnostics of a replay
     * @param adapter the active adapter, which decodes packets of its replays
     * @param executor executor for file work and decoding
     */
    public DefaultPacketInspectionService(
            boolean enabled,
            ReplayOpener opener,
            ReplayArtifactReader artifacts,
            ReplayAdapter adapter,
            Executor executor) {
        this.enabled = enabled;
        this.opener = Objects.requireNonNull(opener, "opener");
        this.artifacts = Objects.requireNonNull(artifacts, "artifacts");
        this.adapter = Objects.requireNonNull(adapter, "adapter");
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
        return Background.supply(executor, replayId, () -> {
            boolean opened = false;
            try {
                PacketInspection inspection = openNow(replayId);
                opened = true;
                return inspection;
            } finally {
                if (!opened) {
                    openCount.decrementAndGet();
                }
            }
        });
    }

    private PacketInspection openNow(ReplayId replayId) throws IOException {
        StoredReplay replay = opener.openStored(replayId);
        return inspection(replay, diagnostics(replay.verified()));
    }

    /** The replays that are being inspected. */
    @Override
    public Set<ReplayId> replays() {
        return open.stream().map(inspection -> inspection.overview().replayId()).collect(Collectors.toSet());
    }

    /** Closes the inspections of a deleted replay. */
    @Override
    public void drop(ReplayId replayId) {
        List.copyOf(open).stream()
                .filter(inspection -> inspection.overview().replayId().equals(replayId))
                .forEach(DefaultPacketInspection::close);
    }

    /** Closes every open inspection. */
    @Override
    public void close() {
        closed = true;
        List.copyOf(open).forEach(DefaultPacketInspection::close);
    }

    private PacketInspection inspection(
            StoredReplay replay, Optional<RecordingDiagnostics> diagnostics) {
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
                replay.id(),
                manifest.durationNanos(),
                manifest.tracks().stream()
                        .sorted(Comparator.comparingInt((TrackSpec track) -> track.id().value()))
                        .map(track -> new InspectionOverview.InspectedTrack(
                                track.id().value(),
                                track.type().id(),
                                track.recordedWorld(),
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
                replay, overview, names, dispositions, inspector, executor, this::released);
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
    private Optional<RecordingDiagnostics> diagnostics(ReplayArtifactReader.VerifiedReplay replay) {
        Optional<ReplayManifest.ArtifactFile> file = replay.manifest()
                .featureFiles(ReplayFeatures.DIAGNOSTICS).stream()
                .filter(candidate -> candidate.path().equals(RecordingDiagnostics.PATH))
                .findFirst();
        if (file.isEmpty()) {
            return Optional.empty();
        }
        try {
            Path copy = artifacts.createWorkFile("inspect-", ".json");
            try {
                return Optional.of(new RecordingDiagnosticsCodec().read(
                        artifacts.fetchVerified(replay, file.get(), copy)));
            } finally {
                Files.deleteIfExists(copy);
            }
        } catch (IOException | RuntimeException failure) {
            LOGGER.log(System.Logger.Level.WARNING,
                    "inspecting without recording diagnostics: " + replay.replayId(), failure);
            return Optional.empty();
        }
    }

    private static String shortName(String name) {
        return name.startsWith(PREFIX) ? name.substring(PREFIX.length()) : name;
    }
}
