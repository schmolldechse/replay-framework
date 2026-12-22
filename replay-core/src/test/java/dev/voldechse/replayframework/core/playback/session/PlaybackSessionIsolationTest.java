package dev.voldechse.replayframework.core.playback.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.voldechse.replayframework.api.ReplayDefaults;
import dev.voldechse.replayframework.api.event.ReplayEventPublisher;
import dev.voldechse.replayframework.api.failure.ReplayFailureCode;
import dev.voldechse.replayframework.api.id.PlaybackSessionId;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.playback.PlaybackBufferOptions;
import dev.voldechse.replayframework.api.playback.PlaybackEndReason;
import dev.voldechse.replayframework.api.playback.PlaybackSession;
import dev.voldechse.replayframework.api.playback.PlaybackSnapshot;
import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.api.playback.PlaybackStatus;
import dev.voldechse.replayframework.api.playback.ViewerBusyException;
import dev.voldechse.replayframework.api.recording.RecordingOptions;
import dev.voldechse.replayframework.api.recording.ReplayBudget;
import dev.voldechse.replayframework.core.TestPlugin;
import dev.voldechse.replayframework.core.async.TestOwner;
import dev.voldechse.replayframework.core.event.ReplayEventDispatcher;
import dev.voldechse.replayframework.core.playback.metrics.PlaybackDiagnosticsSettings;
import dev.voldechse.replayframework.core.playback.metrics.PlaybackMetricsRecorder;
import dev.voldechse.replayframework.core.playback.state.ContainerStates;
import dev.voldechse.replayframework.core.playback.state.StateTracks;
import dev.voldechse.replayframework.core.playback.state.SubjectStates;
import dev.voldechse.replayframework.core.playback.timeline.PlaybackTimeline;
import dev.voldechse.replayframework.core.playback.timeline.TestData;
import dev.voldechse.replayframework.core.playback.timeline.TestTimelines;
import dev.voldechse.replayframework.core.playback.timeline.TestViewer;
import dev.voldechse.replayframework.core.playback.track.SceneTracks;
import dev.voldechse.replayframework.core.playback.track.TestTrack;
import dev.voldechse.replayframework.core.playback.viewer.ViewerDimensions;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.track.TrackId;
import dev.voldechse.replayframework.format.track.TrackSpec;
import dev.voldechse.replayframework.format.track.type.GlobalTrack;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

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
    void eventListenerFailureDoesNotStopOtherListenersOrTerminalCompletion() {
        PlaybackSessionId sessionId = PlaybackSessionId.random();
        ReplayId replayId = ReplayId.random();
        UUID viewerId = UUID.randomUUID();
        PlaybackEventDispatcher dispatcher = new PlaybackEventDispatcher(
                new ReplayEventDispatcher(Runnable::run, ignored -> {
                }));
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
        PlaybackEventDispatcher dispatcher = new PlaybackEventDispatcher(new ReplayEventDispatcher(
                ignored -> {
                    // The executor never runs: only synchronous events arrive.
                },
                ignored -> {
                }));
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
