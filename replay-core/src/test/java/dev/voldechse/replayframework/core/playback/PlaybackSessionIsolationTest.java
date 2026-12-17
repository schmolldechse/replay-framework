package dev.voldechse.replayframework.core.playback;

import dev.voldechse.replayframework.core.TestPlugin;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.track.TrackDescriptor;
import dev.voldechse.replayframework.format.PacketPhase;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpointWriter;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpoint;
import dev.voldechse.replayframework.format.segment.ReplaySegmentWriter;
import dev.voldechse.replayframework.format.segment.SegmentHeader;
import dev.voldechse.replayframework.format.index.ReplayIndexWriter;
import dev.voldechse.replayframework.format.index.SegmentWindow;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.storage.local.LocalReplayStorage;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.replay.ReplayStorageBackend;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.api.replay.IncompatibleReplayException;
import dev.voldechse.replayframework.api.replay.ReplayCompatibility;
import dev.voldechse.replayframework.core.port.ReplayRepository.ReplayRow;
import java.nio.file.Files;
import java.io.IOException;
import java.util.HexFormat;
import java.security.MessageDigest;
import dev.voldechse.replayframework.api.failure.ReplayFailureCode;
import dev.voldechse.replayframework.api.ReplayDefaults;
import dev.voldechse.replayframework.api.recording.RecordingOptions;
import dev.voldechse.replayframework.api.recording.ReplayBudget;
import dev.voldechse.replayframework.api.playback.ViewerBusyException;
import dev.voldechse.replayframework.adapter.StubPlaybackBridge;

import dev.voldechse.replayframework.adapter.AdapterDescriptor;
import dev.voldechse.replayframework.adapter.CheckpointEncoder;
import dev.voldechse.replayframework.adapter.CaptureBridge;
import dev.voldechse.replayframework.api.event.ReplayEventPublisher;
import dev.voldechse.replayframework.api.id.PlaybackSessionId;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.query.ReplayPage;
import dev.voldechse.replayframework.api.query.ReplayQuery;
import dev.voldechse.replayframework.api.playback.PlaybackRequest;
import dev.voldechse.replayframework.api.playback.PlaybackSession;
import dev.voldechse.replayframework.api.playback.PlaybackEndReason;
import dev.voldechse.replayframework.api.playback.PlaybackSnapshot;
import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.api.playback.PlaybackStatus;
import dev.voldechse.replayframework.adapter.PacketRegistry;
import dev.voldechse.replayframework.adapter.PlaybackBridge;
import dev.voldechse.replayframework.adapter.ReplayAdapter;
import dev.voldechse.replayframework.api.playback.PlaybackBufferOptions;
import dev.voldechse.replayframework.core.artifact.ArtifactIntegrityVerifier;
import dev.voldechse.replayframework.core.artifact.ReplayArtifactReader;
import dev.voldechse.replayframework.core.playback.buffer.PrefetchPlanner;
import dev.voldechse.replayframework.core.playback.cache.SegmentCache;
import dev.voldechse.replayframework.core.port.ReplayRepository;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.index.ReplayIndex;
import dev.voldechse.replayframework.format.manifest.ReplayManifestCodec;
import dev.voldechse.replayframework.format.index.SeekPoint;
import dev.voldechse.replayframework.storage.ArtifactKey;
import dev.voldechse.replayframework.storage.ByteRange;
import dev.voldechse.replayframework.storage.ReplayStorage;
import dev.voldechse.replayframework.storage.StagingReplay;
import java.util.ArrayList;
import java.util.List;
import java.time.Duration;
import java.nio.file.Path;
import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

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
        assertEquals(1, repository.findCalls.get());

        assertThrows(
                java.util.concurrent.CompletionException.class,
                () -> service.open(request).toCompletableFuture().join());
        assertEquals(1, repository.findCalls.get());
        assertEquals(0, storage.existsCalls.get());

        repository.result.complete(Optional.empty());
        java.util.concurrent.CompletionException missing = assertThrows(
                java.util.concurrent.CompletionException.class,
                () -> firstOpen.toCompletableFuture().join());
        org.junit.jupiter.api.Assertions.assertInstanceOf(
                dev.voldechse.replayframework.api.replay.ReplayNotFoundException.class, missing.getCause());

        assertThrows(
                java.util.concurrent.CompletionException.class,
                () -> service.open(request).toCompletableFuture().join());
        assertEquals(2, repository.findCalls.get());
    }

    @Test
    void aReplayOfAnotherProtocolFailsTheOpenAsIncompatible(@TempDir Path temporaryDirectory) throws Exception {
        ReplayId replayId = ReplayId.random();
        LocalReplayStorage storage = new LocalReplayStorage(temporaryDirectory.resolve("storage"), Runnable::run);
        ReplayManifest manifest = publishForeign(temporaryDirectory, storage, replayId, 5, java.util.Set.of());

        IncompatibleReplayException incompatible =
                openIncompatible(temporaryDirectory, storage, replayId, manifest);

        org.junit.jupiter.api.Assertions.assertInstanceOf(
                ReplayCompatibility.AdapterMissing.class, incompatible.compatibility());
    }

    @Test
    void aReplayWithAnUnknownRequiredFeatureFailsTheOpenAsIncompatible(@TempDir Path temporaryDirectory)
            throws Exception {
        ReplayId replayId = ReplayId.random();
        LocalReplayStorage storage = new LocalReplayStorage(temporaryDirectory.resolve("storage"), Runnable::run);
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
    void timelineObserverReceivesStatusAndTerminalTransitions() {
        List<PlaybackStatus> statuses = new ArrayList<>();
        List<PlaybackStatus> completions = new ArrayList<>();
        List<PlaybackEndReason> reasons = new ArrayList<>();
        PlaybackTimeline.Listener listener = new PlaybackTimeline.Listener() {
            @Override
            public void onStatusChanged(
                    PlaybackStatus previous,
                    PlaybackStatus current,
                    PlaybackSnapshot snapshot) {
                statuses.add(current);
            }

            @Override
            public void onCompleted(PlaybackSnapshot snapshot, PlaybackEndReason reason, Throwable failure) {
                completions.add(snapshot.status());
                reasons.add(reason);
            }
        };
        PlaybackTimeline.PlaybackData data = new PlaybackTimeline.PlaybackData() {
            @Override
            public CompletionStage<PlaybackTimeline.BufferProgress> ensureAvailable(
                    Duration position,
                    PlaybackSpeed speed,
                    PrefetchPlanner.Direction direction) {
                return CompletableFuture.completedFuture(new PlaybackTimeline.BufferProgress(
                        Duration.ZERO,
                        Duration.ofSeconds(20L), true));
            }

            @Override
            public CompletionStage<List<RawPacketFrame>> checkpointFrames(SeekPoint point) {
                return CompletableFuture.completedFuture(List.of());
            }

            @Override
            public CompletionStage<List<RawPacketFrame>> framesBetween(
                    Duration startInclusive,
                    Duration endInclusive) {
                return CompletableFuture.completedFuture(List.of());
            }

            @Override
            public PlaybackTimeline.BufferProgress progress(Duration position) {
                return new PlaybackTimeline.BufferProgress(
                        Duration.ZERO,
                        Duration.ofSeconds(20L), true);
            }

            @Override
            public void close() {
            }
        };
        PlaybackBridge bridge = new StubPlaybackBridge() {
            @Override
            public void setIdentityContext(dev.voldechse.replayframework.adapter.playback.PlaybackIdentityContext context) {
                java.util.Objects.requireNonNull(context);
            }

            @Override
            public void send(RawPacketFrame frame) {
            }

            @Override
            public void resetView() {
            }

            @Override
            public void close() {
            }
        };
        PlaybackTimeline timeline = new PlaybackTimeline(
                Duration.ofSeconds(20L),
                ReplayIndex.of(List.of(new SeekPoint(0L, 0, 0, 0L, true)), List.of()),
                data,
                bridge,
                PlaybackBufferOptions.builder().build(),
                Runnable::run,
                System::nanoTime,
                listener);

        timeline.prepare().toCompletableFuture().join();
        timeline.closeAsync().toCompletableFuture().join();

        assertEquals(List.of(PlaybackStatus.BUFFERING, PlaybackStatus.PAUSED,
                PlaybackStatus.CLOSED), statuses);
        assertEquals(List.of(PlaybackStatus.CLOSED), completions);
        assertEquals(List.of(PlaybackEndReason.CLOSED), reasons);
    }

    @Test
    void endedTimelineCanRestartAndReconstructItsInitialView() {
        PlaybackTimeline timeline = timeline(new TrackingPlaybackData(), new TrackingBridge());
        timeline.prepare().toCompletableFuture().join();

        assertEquals(
                PlaybackStatus.ENDED,
                timeline.seekTo(Duration.ofSeconds(20L)).toCompletableFuture().join().status());
        assertEquals(
                PlaybackStatus.PAUSED,
                timeline.restart().toCompletableFuture().join().status());

        timeline.closeAsync().toCompletableFuture().join();
    }

    @Test
    void sessionsKeepTimelineStateAndResourcesIndependent() {
        PlaybackCoordinator coordinator = new PlaybackCoordinator();
        TrackingPlaybackData firstData = new TrackingPlaybackData();
        TrackingPlaybackData secondData = new TrackingPlaybackData();
        TrackingBridge firstBridge = new TrackingBridge();
        TrackingBridge secondBridge = new TrackingBridge();
        PlaybackTimeline firstTimeline = timeline(firstData, firstBridge);
        PlaybackTimeline secondTimeline = timeline(secondData, secondBridge);
        firstTimeline.prepare().toCompletableFuture().join();
        secondTimeline.prepare().toCompletableFuture().join();

        DefaultPlaybackSession first = new DefaultPlaybackSession(
                PlaybackSessionId.random(),
                ReplayId.random(),
                UUID.randomUUID(),
                firstTimeline,
                coordinator);
        DefaultPlaybackSession second = new DefaultPlaybackSession(
                PlaybackSessionId.random(),
                first.replayId(),
                UUID.randomUUID(),
                secondTimeline,
                coordinator);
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
        assertEquals(1, firstData.closeCount.get());
        assertEquals(1, firstBridge.closeCount.get());
        assertEquals(0, secondData.closeCount.get());
        assertEquals(0, secondBridge.closeCount.get());
        assertEquals(java.util.Optional.empty(), coordinator.active(first.id()));
        assertSame(second, coordinator.active(second.id()).orElseThrow());

        second.close().toCompletableFuture().join();
        assertEquals(1, secondData.closeCount.get());
        assertEquals(1, secondBridge.closeCount.get());
    }

    @Test
    void reachingTheEndKeepsTheSessionOpen() {
        List<PlaybackEndReason> reasons = new ArrayList<>();
        PlaybackTimeline timeline = timeline(new TrackingPlaybackData(), new TrackingBridge(), completionsInto(reasons));
        timeline.prepare().toCompletableFuture().join();

        timeline.seekTo(Duration.ofSeconds(20L)).toCompletableFuture().join();
        assertEquals(List.of(), reasons);

        timeline.closeAsync().toCompletableFuture().join();
        assertEquals(List.of(PlaybackEndReason.CLOSED), reasons);
    }

    @Test
    void closingNowReportsTheCompletionBeforeTheResourcesAreFreed() {
        List<PlaybackEndReason> reasons = new ArrayList<>();
        TrackingPlaybackData data = new TrackingPlaybackData();
        // Work queued on the command executor waits until the test runs it.
        java.util.Queue<Runnable> later = new java.util.ArrayDeque<>();
        PlaybackTimeline timeline = new PlaybackTimeline(
                Duration.ofSeconds(20L),
                ReplayIndex.of(List.of(new SeekPoint(0L, 0, 0, 0L, true)), List.of()),
                data,
                new TrackingBridge(),
                PlaybackBufferOptions.builder().build(),
                later::add,
                System::nanoTime,
                completionsInto(reasons));

        timeline.closeNow(PlaybackEndReason.VIEWER_DISCONNECTED);

        assertEquals(List.of(PlaybackEndReason.VIEWER_DISCONNECTED), reasons);
        assertEquals(0, data.closeCount.get());
        while (!later.isEmpty()) {
            later.poll().run();
        }
        assertEquals(1, data.closeCount.get());
        assertEquals(List.of(PlaybackEndReason.VIEWER_DISCONNECTED), reasons);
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

    private static PlaybackTimeline.Listener completionsInto(List<PlaybackEndReason> reasons) {
        return new PlaybackTimeline.Listener() {
            @Override
            public void onCompleted(PlaybackSnapshot snapshot, PlaybackEndReason reason, Throwable failure) {
                reasons.add(reason);
            }
        };
    }

    private static PlaybackTimeline timeline(
            TrackingPlaybackData data,
            TrackingBridge bridge) {
        return timeline(data, bridge, PlaybackTimeline.Listener.noOp());
    }

    private static PlaybackTimeline timeline(
            TrackingPlaybackData data,
            TrackingBridge bridge,
            PlaybackTimeline.Listener listener) {
        return new PlaybackTimeline(
                Duration.ofSeconds(20L),
                ReplayIndex.of(List.of(new SeekPoint(0L, 0, 0, 0L, true)), List.of()),
                data,
                bridge,
                PlaybackBufferOptions.builder().build(),
                Runnable::run,
                System::nanoTime,
                listener);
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
            public java.util.List<dev.voldechse.replayframework.api.playback.PlaybackContribution> contributions() {
                return java.util.List.of();
            }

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
            public CompletionStage<List<dev.voldechse.replayframework.api.playback.RecordedPlayer>> recordedPlayers() {
                return CompletableFuture.completedFuture(List.of());
            }

            @Override
            public CompletionStage<java.util.Optional<dev.voldechse.replayframework.api.playback.SubjectState>> state(
                    dev.voldechse.replayframework.api.playback.RecordedSubject subject) {
                return CompletableFuture.completedFuture(java.util.Optional.empty());
            }

            @Override
            public CompletionStage<java.util.Optional<dev.voldechse.replayframework.api.playback.SubjectState>> container(
                    net.kyori.adventure.key.Key world,
                    dev.voldechse.replayframework.api.recording.BlockPosition position) {
                return CompletableFuture.completedFuture(java.util.Optional.empty());
            }

            @Override
            public java.util.Optional<dev.voldechse.replayframework.api.playback.RecordedEntity> entity(
                    int clientEntityId) {
                return java.util.Optional.empty();
            }

            @Override
            public List<dev.voldechse.replayframework.api.playback.RecordedEntity> entities() {
                return List.of();
            }

            @Override
            public net.kyori.adventure.key.Key viewedWorld() {
                return net.kyori.adventure.key.Key.key("minecraft:overworld");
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

        return org.junit.jupiter.api.Assertions.assertInstanceOf(
                IncompatibleReplayException.class, failure.getCause());
    }

    /** Publishes a one-segment replay with the given protocol and required features. */
    private static ReplayManifest publishForeign(Path root, LocalReplayStorage storage, ReplayId replayId, int protocol,
            java.util.Set<String> requiredFeatures) throws Exception {
        String adapterId = "paper-26.2";
        TrackDescriptor track = TrackDescriptor.global(0);
        Path source = root.resolve("source");
        String checkpoint = "tracks/0/checkpoints/00000000.checkpoint";
        String segment = "tracks/0/segments/00000000.segment";
        String index = "tracks/0/index.bin";
        RawPacketFrame frame = new RawPacketFrame(0L, 0L, 0, PacketPhase.PLAY, 7, PacketPayload.copyOf(new byte[] {0}));
        new ReplayCheckpointWriter(source.resolve(checkpoint), adapterId, track)
                .write(new ReplayCheckpoint(0, 0L, List.of(frame)));
        SegmentHeader header;
        try (ReplaySegmentWriter writer = new ReplaySegmentWriter(source.resolve(segment), adapterId, track)) {
            writer.append(frame);
            header = writer.finish();
        }
        new ReplayIndexWriter().write(source.resolve(index), ReplayIndex.of(
                List.of(new SeekPoint(0L, 0, 0, 0L, true)),
                List.of(new SegmentWindow(header.startElapsedNanos(), header.endElapsedNanos(), header.frameCount()))));
        List<ReplayManifest.ArtifactFile> files = new java.util.ArrayList<>();
        files.add(artifact(source, ReplayManifest.ArtifactType.SEGMENT, segment));
        files.add(artifact(source, ReplayManifest.ArtifactType.CHECKPOINT, checkpoint));
        files.add(artifact(source, ReplayManifest.ArtifactType.INDEX, index));
        ReplayManifest manifest = new ReplayManifest(2, requiredFeatures, java.util.Set.of(),
                replayId.value().toString(), adapterId, protocol,
                PacketRegistry.of(List.of()).fingerprint(), 1, 1L, List.of(track), files, java.util.List.of());
        new ReplayManifestCodec().write(source.resolve("manifest.json"), manifest);

        StagingReplay staging = storage.stage(replayId).toCompletableFuture().get();
        for (String path : List.of(checkpoint, segment, index, "manifest.json")) {
            storage.put(staging, ArtifactKey.of(path), source.resolve(path)).toCompletableFuture().get();
        }
        storage.publish(staging).toCompletableFuture().get();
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
            public dev.voldechse.replayframework.adapter.SceneObservation sceneObservation() {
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
                Runnable::run,
                temporaryDirectory.resolve("artifact-work"));
        SegmentCache segmentCache = (replay, segment) ->
                CompletableFuture.failedFuture(new AssertionError("segment cache must not be used"));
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
                Runnable::run,
                Runnable::run,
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
        private final CompletableFuture<Optional<ReplayRow>> result = new CompletableFuture<>();

        @Override
        public CompletionStage<ReplayRow> create(ReplayCreate command) {
            return unsupported();
        }

        @Override
        public CompletionStage<Optional<ReplayRow>> find(ReplayId replayId) {
            findCalls.incrementAndGet();
            return result;
        }

        @Override
        public CompletionStage<java.util.List<String>> metadataValues(
                net.kyori.adventure.key.Key key, int limit) {
            throw new UnsupportedOperationException();
        }

        @Override
        public CompletionStage<ReplayPage<ReplayRow>> page(ReplayQuery query) {
            return unsupported();
        }

        @Override
        public CompletionStage<ReplayRow> transition(ReplayTransition command) {
            return unsupported();
        }

        @Override
        public CompletionStage<Void> delete(ReplayId replayId) {
            return unsupported();
        }

        private static <T> CompletionStage<T> unsupported() {
            return CompletableFuture.failedFuture(new UnsupportedOperationException());
        }
    }

    private static final class CountingStorage implements ReplayStorage {
        private final AtomicInteger existsCalls = new AtomicInteger();

        @Override
        public CompletionStage<StagingReplay> stage(ReplayId replayId) {
            return unsupported();
        }

        @Override
        public CompletionStage<Void> put(StagingReplay staging, ArtifactKey key, Path source) {
            return unsupported();
        }

        @Override
        public CompletionStage<Void> publish(StagingReplay staging) {
            return unsupported();
        }

        @Override
        public CompletionStage<Path> fetch(
                ReplayId replayId,
                ArtifactKey key,
                Optional<ByteRange> range,
                Path target) {
            return unsupported();
        }

        @Override
        public CompletionStage<Boolean> exists(ReplayId replayId, ArtifactKey key) {
            existsCalls.incrementAndGet();
            return unsupported();
        }

        @Override
        public CompletionStage<Void> delete(ReplayId replayId) {
            return unsupported();
        }

        private static <T> CompletionStage<T> unsupported() {
            return CompletableFuture.failedFuture(new UnsupportedOperationException());
        }
    }

    private static final class TrackingPlaybackData implements PlaybackTimeline.PlaybackData {
        private final AtomicInteger closeCount = new AtomicInteger();

        @Override
        public CompletionStage<PlaybackTimeline.BufferProgress> ensureAvailable(
                Duration position,
                PlaybackSpeed speed,
                PrefetchPlanner.Direction direction) {
            return CompletableFuture.completedFuture(new PlaybackTimeline.BufferProgress(
                    Duration.ZERO,
                    Duration.ofSeconds(20L), true));
        }

        @Override
        public CompletionStage<List<RawPacketFrame>> checkpointFrames(SeekPoint point) {
            return CompletableFuture.completedFuture(List.of());
        }

        @Override
        public CompletionStage<List<RawPacketFrame>> framesBetween(
                Duration startInclusive,
                Duration endInclusive) {
            return CompletableFuture.completedFuture(List.of());
        }

        @Override
        public PlaybackTimeline.BufferProgress progress(Duration position) {
            return new PlaybackTimeline.BufferProgress(
                    Duration.ZERO,
                    Duration.ofSeconds(20L), true);
        }

        @Override
        public void close() {
            closeCount.incrementAndGet();
        }
    }

    private static final class TrackingBridge extends StubPlaybackBridge {
        private final AtomicInteger closeCount = new AtomicInteger();
        private final AtomicInteger resetCount = new AtomicInteger();
        private volatile String viewedWorld;

        @Override
        public void viewWorld(String recordedWorld) {
            viewedWorld = recordedWorld;
        }

        @Override
        public java.util.Optional<String> viewedWorld() {
            return java.util.Optional.ofNullable(viewedWorld);
        }

        @Override

        public void setIdentityContext(dev.voldechse.replayframework.adapter.playback.PlaybackIdentityContext context) {

            java.util.Objects.requireNonNull(context);

        }



        @Override

        public void send(RawPacketFrame frame) {
        }

        @Override
        public void resetView() {
            resetCount.incrementAndGet();
        }

        @Override
        public void close() {
            closeCount.incrementAndGet();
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
