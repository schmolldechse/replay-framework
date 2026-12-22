package dev.voldechse.replayframework.core.playback;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.voldechse.replayframework.adapter.AdapterDescriptor;
import dev.voldechse.replayframework.adapter.PacketRegistry;
import dev.voldechse.replayframework.adapter.ReplayAdapter;
import dev.voldechse.replayframework.adapter.capture.CaptureBridge;
import dev.voldechse.replayframework.adapter.capture.SceneObservation;
import dev.voldechse.replayframework.adapter.checkpoint.CheckpointEncoder;
import dev.voldechse.replayframework.adapter.playback.PlaybackBridge;
import dev.voldechse.replayframework.api.ReplayDefaults;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.playback.PlaybackBufferOptions;
import dev.voldechse.replayframework.api.playback.PlaybackRequest;
import dev.voldechse.replayframework.api.playback.PlaybackSession;
import dev.voldechse.replayframework.api.playback.ViewerBusyException;
import dev.voldechse.replayframework.api.query.ReplayPage;
import dev.voldechse.replayframework.api.query.ReplayQuery;
import dev.voldechse.replayframework.api.recording.RecordingOptions;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.api.recording.ReplayBudget;
import dev.voldechse.replayframework.api.replay.IncompatibleReplayException;
import dev.voldechse.replayframework.api.replay.ReplayCompatibility;
import dev.voldechse.replayframework.api.replay.ReplayNotFoundException;
import dev.voldechse.replayframework.api.replay.ReplayStorageBackend;
import dev.voldechse.replayframework.core.artifact.ArtifactIntegrityVerifier;
import dev.voldechse.replayframework.core.artifact.ReplayArtifactReader;
import dev.voldechse.replayframework.core.event.ReplayEventDispatcher;
import dev.voldechse.replayframework.core.playback.cache.SegmentCache;
import dev.voldechse.replayframework.core.playback.session.PlaybackCoordinator;
import dev.voldechse.replayframework.core.playback.session.PlaybackEventDispatcher;
import dev.voldechse.replayframework.core.port.ReplayRepository;
import dev.voldechse.replayframework.core.port.ReplayRepository.ReplayRow;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpoint;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpointWriter;
import dev.voldechse.replayframework.format.checkpoint.StatePart;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import dev.voldechse.replayframework.format.index.ReplayIndex;
import dev.voldechse.replayframework.format.index.ReplayIndexWriter;
import dev.voldechse.replayframework.format.index.SeekPoint;
import dev.voldechse.replayframework.format.index.SegmentWindow;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.manifest.ReplayManifestCodec;
import dev.voldechse.replayframework.format.segment.ReplaySegmentWriter;
import dev.voldechse.replayframework.format.segment.SegmentHeader;
import dev.voldechse.replayframework.format.track.TrackId;
import dev.voldechse.replayframework.format.track.TrackSpec;
import dev.voldechse.replayframework.format.track.type.GlobalTrack;
import dev.voldechse.replayframework.storage.ArtifactKey;
import dev.voldechse.replayframework.storage.ByteRange;
import dev.voldechse.replayframework.storage.ReplayStorage;
import dev.voldechse.replayframework.storage.StagingReplay;
import dev.voldechse.replayframework.storage.local.LocalReplayStorage;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class DefaultPlaybackServiceTest {

    private static final ReplayDefaults DEFAULTS = new ReplayDefaults(
            ReplayBudget.builder().maxSegmentBytes(64L).build(),
            RecordingOptions.defaults(),
            PlaybackBufferOptions.builder().build());

    @Test
    void serviceReservesViewerBeforeRepositoryAndArtifactAccess(@TempDir Path temporaryDirectory) {
        BlockingRepository repository = new BlockingRepository();
        CountingStorage storage = new CountingStorage();
        DefaultPlaybackService service = service(repository, storage, temporaryDirectory);
        UUID viewerId = UUID.randomUUID();
        ReplayId replayId = ReplayId.random();
        PlaybackRequest request = PlaybackRequest.builder(DEFAULTS)
                .replay(replayId)
                .viewer(viewer(viewerId))
                .build();

        CompletionStage<PlaybackSession> firstOpen = service.open(request);
        repository.asked.acquireUninterruptibly();

        assertInstanceOf(ViewerBusyException.class, failureOf(service.open(request)));
        assertEquals(1, repository.findCalls.get());
        assertEquals(0, storage.existsCalls.get());

        repository.result.complete(Optional.empty());
        assertInstanceOf(ReplayNotFoundException.class, failureOf(firstOpen));

        assertInstanceOf(ReplayNotFoundException.class, failureOf(service.open(request)));
        assertEquals(2, repository.findCalls.get());
    }

    private static Throwable failureOf(CompletionStage<?> stage) {
        return assertThrows(
                CompletionException.class,
                () -> stage.toCompletableFuture().orTimeout(10L, TimeUnit.SECONDS).join()).getCause();
    }

    @Test
    void aReplayOfAnotherProtocolFailsTheOpenAsIncompatible(@TempDir Path temporaryDirectory) throws Exception {
        ReplayId replayId = ReplayId.random();
        LocalReplayStorage storage = new LocalReplayStorage(temporaryDirectory.resolve("storage"));
        ReplayManifest manifest = publishForeign(temporaryDirectory, storage, replayId, 5, java.util.Set.of());

        IncompatibleReplayException incompatible =
                openIncompatible(temporaryDirectory, storage, replayId, manifest);

        assertInstanceOf(
                ReplayCompatibility.AdapterMissing.class, incompatible.compatibility());
    }

    @Test
    void aReplayWithAnUnknownRequiredFeatureFailsTheOpenAsIncompatible(@TempDir Path temporaryDirectory)
            throws Exception {
        ReplayId replayId = ReplayId.random();
        LocalReplayStorage storage = new LocalReplayStorage(temporaryDirectory.resolve("storage"));
        ReplayManifest manifest = publishForeign(temporaryDirectory, storage, replayId, 5, java.util.Set.of("voice"));

        IncompatibleReplayException incompatible =
                openIncompatible(temporaryDirectory, storage, replayId, manifest);

        org.junit.jupiter.api.Assertions.assertEquals(
                ReplayCompatibility.UnknownRequiredFeatures.of(java.util.Set.of("voice")),
                incompatible.compatibility());
    }

    private static IncompatibleReplayException openIncompatible(
            Path temporaryDirectory, LocalReplayStorage storage, ReplayId replayId, ReplayManifest manifest)
            throws Exception {
        byte[] bytes = Files.readAllBytes(temporaryDirectory.resolve("source/manifest.json"));
        ReplayRow row = new ReplayRow(
                replayId, "replay", "", RecordingStatus.AVAILABLE,
                Optional.empty(), Optional.empty(), Optional.empty(),
                manifest.adapterId(), manifest.protocolVersion(), manifest.format(), manifest.payloadVersion(),
                ReplayStorageBackend.LOCAL, replayId.toString(),
                manifest.durationNanos(), 0L, 0L, 0L, 0L,
                Optional.of(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))),
                Instant.parse("2026-08-25T08:00:00Z"), Optional.empty(), Optional.empty(),
                Document.empty(), 0L, 0L);
        BlockingRepository repository = new BlockingRepository();
        repository.result.complete(Optional.of(row));
        PlaybackRequest request = PlaybackRequest.builder(DEFAULTS)
                .replay(replayId)
                .viewer(viewer(UUID.randomUUID()))
                .build();

        java.util.concurrent.CompletionException failure = assertThrows(
                java.util.concurrent.CompletionException.class,
                () -> service(repository, storage, temporaryDirectory).open(request).toCompletableFuture().join());

        return assertInstanceOf(
                IncompatibleReplayException.class, failure.getCause());
    }

    /** Publishes a one-segment replay with the given protocol and required features. */
    private static ReplayManifest publishForeign(Path root, LocalReplayStorage storage, ReplayId replayId, int protocol,
            java.util.Set<String> requiredFeatures) throws Exception {
        String adapterId = "paper-26.2";
        TrackSpec track = new GlobalTrack(new TrackId(0));
        Path source = root.resolve("source");
        String checkpoint = "tracks/0/checkpoints/00000000.checkpoint";
        String segment = "tracks/0/segments/00000000.segment";
        String index = "tracks/0/index.bin";
        RawPacketFrame frame = new RawPacketFrame(0L, 0L, 0, 7, PacketPayload.copyOf(new byte[] {0}));
        new ReplayCheckpointWriter(source.resolve(checkpoint), adapterId)
                .write(new ReplayCheckpoint(0, StatePart.single(List.of(frame)), List.of()));
        SegmentHeader header;
        try (ReplaySegmentWriter writer = new ReplaySegmentWriter(source.resolve(segment), adapterId)) {
            writer.append(frame);
            header = writer.finish();
        }
        new ReplayIndexWriter().write(source.resolve(index), ReplayIndex.of(
                List.of(new SeekPoint(0, 0L, true)),
                List.of(new SegmentWindow(header.startElapsedNanos(), header.endElapsedNanos(), header.frameCount()))));
        List<ReplayManifest.ArtifactFile> files = new java.util.ArrayList<>();
        files.add(artifact(source, ReplayManifest.ArtifactType.SEGMENT, segment));
        files.add(artifact(source, ReplayManifest.ArtifactType.CHECKPOINT, checkpoint));
        files.add(artifact(source, ReplayManifest.ArtifactType.INDEX, index));
        ReplayManifest manifest = new ReplayManifest(1, requiredFeatures, java.util.Set.of(),
                replayId.value().toString(), adapterId, protocol,
                PacketRegistry.of(List.of()).fingerprint(), 1, 1L, BarrierTimeline.ofTimes(List.of(0L)), List.of(track), files);
        new ReplayManifestCodec().write(source.resolve("manifest.json"), manifest);

        StagingReplay staging = storage.stage(replayId);
        for (String path : List.of(checkpoint, segment, index, "manifest.json")) {
            storage.put(staging, ArtifactKey.of(path), source.resolve(path));
        }
        storage.publish(staging);
        return manifest;
    }

    private static ReplayManifest.ArtifactFile artifact(Path source, ReplayManifest.ArtifactType type, String path)
            throws IOException, java.security.NoSuchAlgorithmException {
        byte[] bytes = Files.readAllBytes(source.resolve(path));
        return new ReplayManifest.ArtifactFile(type, path, bytes.length,
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));
    }

    /** A part the adapter has to offer and no test calls. */
    private static <T> T unused(Class<T> type) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (proxy, method, arguments) -> {
            throw new AssertionError(method.getName() + " must not be called");
        }));
    }

    private static DefaultPlaybackService service(
            ReplayRepository repository,
            ReplayStorage storage,
            Path temporaryDirectory) {
        PacketRegistry registry = PacketRegistry.of(List.of());
        ReplayAdapter adapter = new ReplayAdapter() {
            @Override
            public SceneObservation sceneObservation() {
                return new dev.voldechse.replayframework.core.FakeSceneObservation();
            }

            @Override
            public AdapterDescriptor descriptor() {
                return new AdapterDescriptor("paper-26.2", 0, 1, registry.fingerprint());
            }

            @Override
            public PacketRegistry packetRegistry() {
                return registry;
            }

            @Override
            public CaptureBridge captureBridge() {
                return unused(CaptureBridge.class);
            }

            @Override
            public CheckpointEncoder checkpointEncoder() {
                return unused(CheckpointEncoder.class);
            }

            @Override
            public PlaybackBridge openPlayback(org.bukkit.entity.Player player) {
                throw new AssertionError("bridge must not be opened");
            }
        };
        ReplayArtifactReader artifactReader = new ReplayArtifactReader(
                storage,
                new ReplayManifestCodec(),
                new ArtifactIntegrityVerifier(),
                temporaryDirectory.resolve("artifact-work"));
        SegmentCache segmentCache = (replay, segment) -> {
            throw new AssertionError("segment cache must not be used");
        };
        PlaybackEventDispatcher dispatcher = new PlaybackEventDispatcher(
                new ReplayEventDispatcher(Runnable::run, ignored -> {
                }));
        return new DefaultPlaybackService(
                repository,
                artifactReader,
                adapter,
                segmentCache,
                new dev.voldechse.replayframework.format.index.ReplayIndexReader(),
                new dev.voldechse.replayframework.format.checkpoint.ReplayCheckpointReader(),
                new dev.voldechse.replayframework.format.segment.ReplaySegmentReader(),
                Thread::startVirtualThread,
                new PlaybackCoordinator(),
                dispatcher,
                new dev.voldechse.replayframework.core.diagnostics.ReplayDiagnostics(),
                (viewer, candidates) -> CompletableFuture.completedFuture(null));
    }

    private static org.bukkit.entity.Player viewer(UUID viewerId) {
        return (org.bukkit.entity.Player) Proxy.newProxyInstance(
                org.bukkit.entity.Player.class.getClassLoader(),
                new Class<?>[]{org.bukkit.entity.Player.class},
                (proxy, method, arguments) -> {
                    if (method.getName().equals("getUniqueId")) {
                        return viewerId;
                    }
                    if (method.getName().equals("toString")) {
                        return "test-player";
                    }
                    return null;
                });
    }

    private static final class BlockingRepository implements ReplayRepository {
        private final AtomicInteger findCalls = new AtomicInteger();
        private final Semaphore asked = new Semaphore(0);
        private final CompletableFuture<Optional<ReplayRow>> result = new CompletableFuture<>();

        @Override
        public ReplayRow create(ReplayCreate command) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<ReplayRow> find(ReplayId replayId) {
            findCalls.incrementAndGet();
            asked.release();
            return result.join();
        }

        @Override
        public java.util.List<String> metadataValues(
                net.kyori.adventure.key.Key key, int limit) {
            throw new UnsupportedOperationException();
        }

        @Override
        public ReplayPage<ReplayRow> page(ReplayQuery query) {
            throw new UnsupportedOperationException();
        }

        @Override
        public ReplayRow transition(ReplayTransition command) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void delete(ReplayId replayId) {
            throw new UnsupportedOperationException();
        }
    }

    private static final class CountingStorage implements ReplayStorage {
        private final AtomicInteger existsCalls = new AtomicInteger();

        @Override
        public StagingReplay stage(ReplayId replayId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void put(StagingReplay staging, ArtifactKey key, Path source) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void publish(StagingReplay staging) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Path fetch(
                ReplayId replayId,
                ArtifactKey key,
                Optional<ByteRange> range,
                Path target) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean exists(ReplayId replayId, ArtifactKey key) {
            existsCalls.incrementAndGet();
            throw new UnsupportedOperationException();
        }

        @Override
        public void delete(ReplayId replayId) {
            throw new UnsupportedOperationException();
        }
    }
}
