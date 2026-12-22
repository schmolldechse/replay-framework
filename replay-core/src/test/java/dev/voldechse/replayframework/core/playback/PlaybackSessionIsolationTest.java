package dev.voldechse.replayframework.core.playback;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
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
import dev.voldechse.replayframework.api.event.ReplayEventPublisher;
import dev.voldechse.replayframework.api.failure.ReplayFailureCode;
import dev.voldechse.replayframework.api.id.PlaybackSessionId;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.playback.PlaybackBufferOptions;
import dev.voldechse.replayframework.api.playback.PlaybackEndReason;
import dev.voldechse.replayframework.api.playback.PlaybackRequest;
import dev.voldechse.replayframework.api.playback.PlaybackSession;
import dev.voldechse.replayframework.api.playback.PlaybackSnapshot;
import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.api.playback.PlaybackStatus;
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
import dev.voldechse.replayframework.core.TestPlugin;
import dev.voldechse.replayframework.core.artifact.ArtifactIntegrityVerifier;
import dev.voldechse.replayframework.core.artifact.ReplayArtifactReader;
import dev.voldechse.replayframework.core.async.TestOwner;
import dev.voldechse.replayframework.core.playback.cache.SegmentCache;
import dev.voldechse.replayframework.core.playback.metrics.PlaybackDiagnosticsSettings;
import dev.voldechse.replayframework.core.playback.metrics.PlaybackMetricsRecorder;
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
import java.time.Duration;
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

final class PlaybackSessionIsolationTest {

    private static final ReplayDefaults DEFAULTS = new ReplayDefaults(
            ReplayBudget.builder().maxSegmentBytes(64L).build(),
            RecordingOptions.defaults(),
            PlaybackBufferOptions.builder().build());

    @Test
    void oneViewerCannotOwnTwoActivePlaybackSessions() {
        PlaybackCoordinator coordinator = new PlaybackCoordinator();
        UUID viewerId = UUID.randomUUID();
        PlaybackSession first = session(viewerId);
        PlaybackSession second = session(viewerId);

        coordinator.reserve(first.id(), viewerId);
        coordinator.register(first);

        assertSame(first, coordinator.active(first.id()).orElseThrow());
        assertThrows(
                ViewerBusyException.class,
                () -> coordinator.reserve(second.id(), viewerId));

        coordinator.release(first.id(), viewerId);
        coordinator.reserve(second.id(), viewerId);
        coordinator.register(second);

        assertSame(second, coordinator.active(second.id()).orElseThrow());
    }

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

    @Test
    void eventListenerFailureDoesNotStopOtherListenersOrTerminalCompletion() {
        PlaybackSessionId sessionId = PlaybackSessionId.random();
        ReplayId replayId = ReplayId.random();
        UUID viewerId = UUID.randomUUID();
        PlaybackEventDispatcher dispatcher = new PlaybackEventDispatcher(
                Runnable::run,
                ignored -> {
                });
        AtomicInteger received = new AtomicInteger();
        AtomicInteger completed = new AtomicInteger();
        ReplayEventPublisher.Subscription failing = dispatcher.subscribe(TestPlugin.enabled(), event -> {
            throw new IllegalStateException("listener failure");
        });
        ReplayEventPublisher.Subscription healthy = dispatcher.subscribe(TestPlugin.enabled(), event -> {
            received.incrementAndGet();
            if (event instanceof ReplayEventPublisher.PlaybackCompleted) {
                completed.incrementAndGet();
            }
        });

        PlaybackSnapshot buffering = snapshot(PlaybackStatus.BUFFERING);
        dispatcher.statusChanged(
                sessionId,
                replayId,
                viewerId,
                PlaybackStatus.PREPARING,
                PlaybackStatus.BUFFERING,
                buffering);
        dispatcher.completed(completion(
                sessionId,
                replayId,
                viewerId,
                PlaybackEndReason.CLOSED,
                snapshot(PlaybackStatus.CLOSED),
                Optional.empty()));

        assertEquals(2, received.get());
        assertEquals(1, completed.get());

        failing.close();
        healthy.close();
        dispatcher.completed(completion(
                sessionId,
                replayId,
                viewerId,
                PlaybackEndReason.CLOSED,
                snapshot(PlaybackStatus.CLOSED),
                Optional.empty()));
        assertEquals(2, received.get());
    }

    @Test
    void sessionsKeepTimelineStateAndResourcesIndependent() {
        PlaybackCoordinator coordinator = new PlaybackCoordinator();
        TestData firstData = new TestData(TestTimelines.DURATION, List.of(), List.of());
        TestData secondData = new TestData(TestTimelines.DURATION, List.of(), List.of());
        TestViewer firstViewer = new TestViewer();
        TestViewer secondViewer = new TestViewer();
        DefaultPlaybackSession first = session(firstData, firstViewer);
        DefaultPlaybackSession second = session(secondData, secondViewer);
        coordinator.reserve(first.id(), first.viewerId());
        coordinator.reserve(second.id(), second.viewerId());
        coordinator.register(first);
        coordinator.register(second);

        first.seekTo(Duration.ofSeconds(5L)).toCompletableFuture().join();
        first.speed(PlaybackSpeed.DOUBLE);

        assertEquals(Duration.ofSeconds(5L), first.snapshot().position());
        assertEquals(Duration.ZERO, second.snapshot().position());
        assertEquals(PlaybackSpeed.DOUBLE, first.snapshot().speed());
        assertEquals(PlaybackSpeed.NORMAL, second.snapshot().speed());

        first.close().toCompletableFuture().join();
        assertEquals(1, firstData.closes);
        assertEquals(1, firstViewer.closes);
        assertEquals(0, secondData.closes);
        assertEquals(0, secondViewer.closes);
        assertEquals(Optional.empty(), coordinator.active(first.id()));
        assertSame(second, coordinator.active(second.id()).orElseThrow());

        second.close().toCompletableFuture().join();
        assertEquals(1, secondData.closes);
        assertEquals(1, secondViewer.closes);
    }

    /** A session over a timeline that was prepared; its replay has one track and nobody to ask about. */
    private static DefaultPlaybackSession session(TestData data, TestViewer viewer) {
        PlaybackTimeline timeline = TestTimelines.timeline(
                data, viewer, new TestOwner(), System::nanoTime, TestTimelines.SILENT);
        timeline.prepare().toCompletableFuture().join();
        PlaybackSessionId id = PlaybackSessionId.random();
        ReplayId replayId = ReplayId.random();
        TrackSpec global = new GlobalTrack(new TrackId(0));
        BarrierTimeline barriers = BarrierTimeline.ofTimes(List.of(0L));
        ReplayManifest manifest = ReplayManifest.of(
                replayId.toString(), "paper-26.2", 0, "fingerprint", 1, TestTimelines.DURATION.toNanos(), barriers,
                List.of(global), List.of(new ReplayManifest.ArtifactFile(
                        ReplayManifest.ArtifactType.INDEX, "tracks/0/index.bin", 1L, "0".repeat(64))));
        StateTracks.Opener opener = track -> {
            throw new AssertionError("nobody asks for a state");
        };
        SceneTracks scene = new SceneTracks(
                TestTrack.of(global, barriers, java.util.Map.of(), List.of()), java.util.Map.of(), barriers,
                manifest.durationNanos(), viewer, track -> {
                    throw new AssertionError("nothing is played");
                });
        return new DefaultPlaybackSession(
                id, replayId, UUID.randomUUID(), timeline,
                new SessionScene(
                        replayId, new ViewerDimensions(java.util.Map.of(), () -> null), scene,
                        new SubjectStates(manifest, viewer, opener), new ContainerStates(manifest, viewer, opener),
                        Runnable::run),
                new PlaybackMetricsRecorder(id.value().toString(), PlaybackDiagnosticsSettings.DEFAULTS,
                        System::nanoTime, PlaybackMetricsRecorder.Alerts.NONE),
                new CompletableFuture<>());
    }

    @Test
    void synchronousCompletionsSkipTheEventExecutor() {
        List<ReplayEventPublisher.ReplayEvent> received = new ArrayList<>();
        PlaybackEventDispatcher dispatcher = new PlaybackEventDispatcher(
                ignored -> {
                    // The executor never runs: only synchronous events arrive.
                },
                ignored -> {
                });
        dispatcher.subscribe(TestPlugin.enabled(), received::add);

        dispatcher.completed(completion(PlaybackSessionId.random(), ReplayId.random(), UUID.randomUUID(),
                PlaybackEndReason.CLOSED, snapshot(PlaybackStatus.CLOSED), Optional.empty()));
        assertEquals(0, received.size());

        dispatcher.completed(completion(PlaybackSessionId.random(), ReplayId.random(), UUID.randomUUID(),
                PlaybackEndReason.VIEWER_DISCONNECTED, snapshot(PlaybackStatus.CLOSED), Optional.empty()));
        assertEquals(1, received.size());
        ReplayEventPublisher.PlaybackCompleted completed =
                (ReplayEventPublisher.PlaybackCompleted) received.getFirst();
        assertEquals(PlaybackEndReason.VIEWER_DISCONNECTED, completed.reason());
    }

    @Test
    void completionRejectsAReasonThatContradictsTheStatus() {
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> new ReplayEventPublisher.PlaybackCompleted(
                        PlaybackSessionId.random(), ReplayId.random(), UUID.randomUUID(),
                        PlaybackStatus.CLOSED, PlaybackEndReason.FAILED, snapshot(PlaybackStatus.CLOSED),
                        Optional.empty(), java.time.Instant.now()));
    }

    private static PlaybackSnapshot snapshot(PlaybackStatus status) {
        return new PlaybackSnapshot(
                Duration.ZERO,
                Duration.ofSeconds(20L),
                PlaybackSpeed.NORMAL,
                status,
                Duration.ZERO,
                Duration.ZERO);
    }

    private static PlaybackSession session(UUID viewerId) {
        PlaybackSessionId sessionId = PlaybackSessionId.random();
        ReplayId replayId = ReplayId.random();
        PlaybackSnapshot snapshot = new PlaybackSnapshot(
                Duration.ZERO,
                Duration.ofSeconds(20L),
                PlaybackSpeed.NORMAL,
                PlaybackStatus.PAUSED,
                Duration.ZERO,
                Duration.ZERO);
        return new PlaybackSession() {
            @Override
            public CompletionStage<ReplayEventPublisher.PlaybackCompleted> completion() {
                return new CompletableFuture<>();
            }

            @Override
            public PlaybackSessionId id() {
                return sessionId;
            }

            @Override
            public ReplayId replayId() {
                return replayId;
            }

            @Override
            public UUID viewerId() {
                return viewerId;
            }

            @Override
            public PlaybackSnapshot snapshot() {
                return snapshot;
            }

            @Override
            public dev.voldechse.replayframework.api.playback.PlaybackMetrics metrics() {
                throw new UnsupportedOperationException("not measured in this test");
            }

            @Override
            public void play() {
            }

            @Override
            public void pause() {
            }

            @Override
            public void speed(PlaybackSpeed speed) {
            }

            @Override
            public CompletionStage<PlaybackSnapshot> restart() {
                return CompletableFuture.completedFuture(snapshot);
            }

            @Override
            public CompletionStage<PlaybackSnapshot> seekTo(Duration position) {
                return CompletableFuture.completedFuture(snapshot);
            }

            @Override
            public CompletionStage<PlaybackSnapshot> seekBy(Duration delta) {
                return CompletableFuture.completedFuture(snapshot);
            }

            @Override
            public dev.voldechse.replayframework.api.playback.PlaybackScene scene() {
                throw new UnsupportedOperationException("no scene in this test");
            }

            @Override
            public CompletionStage<PlaybackSnapshot> switchWorld(
                    net.kyori.adventure.key.Key world,
                    dev.voldechse.replayframework.api.playback.WorldMove move) {
                return CompletableFuture.completedFuture(snapshot);
            }

            @Override
            public CompletionStage<PlaybackSnapshot> close() {
                return CompletableFuture.completedFuture(snapshot);
            }
        };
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
                Runnable::run,
                ignored -> {
                });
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

    private static ReplayEventPublisher.PlaybackCompleted completion(
            PlaybackSessionId sessionId,
            ReplayId replayId,
            UUID viewerId,
            PlaybackEndReason reason,
            PlaybackSnapshot snapshot,
            Optional<ReplayFailureCode> failureCode) {
        return new ReplayEventPublisher.PlaybackCompleted(
                sessionId, replayId, viewerId, snapshot.status(), reason, snapshot, failureCode, Instant.now());
    }
}
