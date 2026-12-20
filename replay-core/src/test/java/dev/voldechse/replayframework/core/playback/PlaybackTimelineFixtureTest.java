package dev.voldechse.replayframework.core.playback;

import dev.voldechse.replayframework.adapter.StubPlaybackBridge;

import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.api.playback.PlaybackBufferOptions;
import dev.voldechse.replayframework.api.playback.PlaybackStatus;
import dev.voldechse.replayframework.adapter.PlaybackEmissionMode;
import dev.voldechse.replayframework.adapter.playback.FrameCursor;
import dev.voldechse.replayframework.adapter.playback.ShownPosition;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.PacketPhase;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import dev.voldechse.replayframework.format.index.ReplayIndex;
import dev.voldechse.replayframework.format.index.SeekPoint;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class PlaybackTimelineFixtureTest {

    @Test
    void speedChangeCommitsPositionWithoutJump() {
        AtomicLong nowNanos = new AtomicLong();
        PlaybackClock clock = new PlaybackClock(
                20_000_000_000L,
                PlaybackSpeed.NORMAL,
                nowNanos::get);

        clock.play(nowNanos.get());
        nowNanos.set(4_000_000_000L);
        assertEquals(4_000_000_000L, clock.positionNanos(nowNanos.get()));

        clock.setSpeed(PlaybackSpeed.QUADRUPLE, nowNanos.get());
        assertEquals(4_000_000_000L, clock.positionNanos(nowNanos.get()));

        nowNanos.set(4_500_000_000L);
        assertEquals(6_000_000_000L, clock.positionNanos(nowNanos.get()));
    }

    @Test
    void supportedSpeedsAdvanceAtTheirDeclaredRates() {
        Map<PlaybackSpeed, Long> expectedPositions = Map.of(
                PlaybackSpeed.QUARTER, 500_000_000L,
                PlaybackSpeed.HALF, 1_000_000_000L,
                PlaybackSpeed.NORMAL, 2_000_000_000L,
                PlaybackSpeed.DOUBLE, 4_000_000_000L,
                PlaybackSpeed.QUADRUPLE, 8_000_000_000L);

        expectedPositions.forEach((speed, expectedPosition) -> {
            AtomicLong nowNanos = new AtomicLong();
            PlaybackClock clock = new PlaybackClock(20_000_000_000L, speed, nowNanos::get);
            clock.play(nowNanos.get());
            nowNanos.set(2_000_000_000L);

            assertEquals(expectedPosition, clock.positionNanos(nowNanos.get()));
        });
    }

    @Test
    void seekResetsViewBeforeCheckpointAndDeltaFrames() {
        Duration duration = Duration.ofSeconds(20L);
        ReplayIndex index = ReplayIndex.of(List.of(
                new SeekPoint(0L, 0, 0, 0L, true),
                new SeekPoint(5_000_000_000L, 1, 1, 16L, true)),
                List.of(new dev.voldechse.replayframework.format.index.SegmentWindow(0L, 4_000_000_000L, 2L),
                        new dev.voldechse.replayframework.format.index.SegmentWindow(5_000_000_000L, 9_000_000_000L, 3L)));
        RawPacketFrame checkpointFrame = frame(0L, 1, 1);
        RawPacketFrame deltaFrame = frame(6_000_000_000L, 2, 2);
        FakePlaybackData data = new FakePlaybackData(
                List.of(checkpointFrame),
                List.of(deltaFrame));
        RecordingBridge bridge = new RecordingBridge();
        SeekEngine engine = new SeekEngine(
                index,
                duration,
                data,
                bridge,
                Runnable::run);

        SeekEngine.SeekResult result = engine
                .seekTo(Duration.ofSeconds(6L), PlaybackSpeed.NORMAL, false, () -> true)
                .toCompletableFuture()
                .join();

        assertEquals(6_000_000_000L, result.positionNanos());
        assertEquals(List.of("reset", checkpointFrame, deltaFrame), bridge.calls);
        assertEquals(new BarrierTimeline.Barrier(1, 5_000_000_000L), data.requestedBoundary);
        assertTrue(result.paused());
        assertEquals(
                new ShownPosition(6_000_000_000L, FrameCursor.at(deltaFrame)),
                bridge.shownPosition());
        assertEquals(List.of(PlaybackEmissionMode.RECONSTRUCTION), bridge.batchModes);
        assertEquals(List.of(2), bridge.batchSizes);
    }

    @Test
    void forwardSeekWithinCheckpointLineageUsesOnlyFramesAfterCursor() {
        Duration duration = Duration.ofSeconds(20L);
        SeekPoint checkpoint = new SeekPoint(0L, 0, 0, 0L, true);
        ReplayIndex index = ReplayIndex.of(List.of(
                checkpoint,
                new SeekPoint(10_000_000_000L, 1, 1, 16L, true)),
                List.of(new dev.voldechse.replayframework.format.index.SegmentWindow(0L, 9_000_000_000L, 2L), new dev.voldechse.replayframework.format.index.SegmentWindow(10_000_000_000L, 12_000_000_000L, 1L)));
        RawPacketFrame alreadyApplied = frame(2_000_000_000L, 2L, 1);
        RawPacketFrame required = frame(4_000_000_000L, 3L, 2);
        FakePlaybackData data = new FakePlaybackData(
                List.of(frame(0L, 0L, 0)),
                List.of(alreadyApplied, required));
        RecordingBridge bridge = new RecordingBridge();
        SeekEngine engine = new SeekEngine(
                index,
                duration,
                data,
                bridge,
                Runnable::run);

        bridge.shownAt(new ShownPosition(2_000_000_000L, FrameCursor.at(alreadyApplied)));

        engine.seekTo(
                        Duration.ofSeconds(6L),
                        PlaybackSpeed.NORMAL,
                        false,
                        true,
                        () -> true)
                .toCompletableFuture()
                .join();

        assertEquals(List.of(required), bridge.calls);
        assertEquals(
                new ShownPosition(6_000_000_000L, FrameCursor.at(required)),
                bridge.shownPosition());
        assertEquals(List.of(PlaybackEmissionMode.RECONSTRUCTION), bridge.batchModes);
    }

    @Test
    void forwardSeekAcrossCheckpointLineageFallsBackToFullRebuild() {
        Duration duration = Duration.ofSeconds(20L);
        ReplayIndex index = ReplayIndex.of(List.of(
                new SeekPoint(0L, 0, 0, 0L, true),
                new SeekPoint(5_000_000_000L, 1, 1, 16L, true)),
                List.of(new dev.voldechse.replayframework.format.index.SegmentWindow(0L, 4_000_000_000L, 2L),
                        new dev.voldechse.replayframework.format.index.SegmentWindow(5_000_000_000L, 9_000_000_000L, 3L)));
        RawPacketFrame checkpointFrame = frame(5_000_000_000L, 5L, 0);
        FakePlaybackData data = new FakePlaybackData(
                List.of(checkpointFrame),
                List.of());
        RecordingBridge bridge = new RecordingBridge();
        SeekEngine engine = new SeekEngine(
                index,
                duration,
                data,
                bridge,
                Runnable::run);

        bridge.shownAt(new ShownPosition(2_000_000_000L, new FrameCursor(2_000_000_000L, 2L, 1)));

        engine.seekTo(
                        Duration.ofSeconds(6L),
                        PlaybackSpeed.NORMAL,
                        false,
                        true,
                        () -> true)
                .toCompletableFuture()
                .join();

        assertEquals(List.of("reset", checkpointFrame), bridge.calls);
        // The checkpoint body stands for every frame at its time; none of them is replayed.
        assertEquals(
                new ShownPosition(6_000_000_000L, FrameCursor.afterAllAt(5_000_000_000L)),
                bridge.shownPosition());
    }

    @Test
    void aLargeRebuildIsOneHandoverAndTheViewersConnectionPacesIt() {
        List<RawPacketFrame> checkpointFrames = new ArrayList<>();
        for (int sequence = 0; sequence < 2_050; sequence++) {
            checkpointFrames.add(frame(0L, 0L, sequence));
        }
        FakePlaybackData data = new FakePlaybackData(checkpointFrames, List.of());
        RecordingBridge bridge = new RecordingBridge();
        SeekEngine engine = new SeekEngine(
                ReplayIndex.of(List.of(new SeekPoint(0L, 0, 0, 0L, true)), List.of()),
                Duration.ofSeconds(1L),
                data,
                bridge,
                Runnable::run);

        engine.seekTo(Duration.ZERO, PlaybackSpeed.NORMAL, false, () -> true)
                .toCompletableFuture()
                .join();

        assertEquals(List.of(2_050), bridge.batchSizes);
    }

    @Test
    void seekWaitsForAvailabilityAndClampsTargetToDuration() {
        Duration duration = Duration.ofSeconds(20L);
        ReplayIndex index = ReplayIndex.of(List.of(new SeekPoint(0L, 0, 0, 0L, true)), List.of());
        CompletableFuture<PlaybackTimeline.BufferProgress> availability = new CompletableFuture<>();
        FakePlaybackData data = new FakePlaybackData(
                List.of(),
                List.of(),
                availability);
        RecordingBridge bridge = new RecordingBridge();
        SeekEngine engine = new SeekEngine(
                index,
                duration,
                data,
                bridge,
                Runnable::run);

        CompletionStage<SeekEngine.SeekResult> result = engine
                .seekTo(Duration.ofSeconds(30L), PlaybackSpeed.NORMAL, true, () -> true);

        assertTrue(!result.toCompletableFuture().isDone());
        assertEquals(List.of(), bridge.calls);

        availability.complete(new PlaybackTimeline.BufferProgress(
                Duration.ZERO,
                Duration.ofSeconds(20L), true));

        SeekEngine.SeekResult applied = result.toCompletableFuture().join();
        assertEquals(20_000_000_000L, applied.positionNanos());
        assertTrue(applied.paused());
        assertEquals(List.of("reset"), bridge.calls);
    }

    @Test
    void schedulerSendsDueFramesInOrderWithoutDuplicateFrames() {
        AtomicLong nowNanos = new AtomicLong();
        PlaybackClock clock = new PlaybackClock(
                20_000_000_000L,
                PlaybackSpeed.NORMAL,
                nowNanos::get);
        clock.play(nowNanos.get());
        RawPacketFrame first = frame(0L, 1, 2);
        RawPacketFrame second = frame(1_000_000_000L, 1, 1);
        RawPacketFrame third = frame(2_000_000_000L, 2, 1);
        RawPacketFrame future = frame(3_000_000_000L, 3, 1);
        FakePlaybackData data = new FakePlaybackData(
                List.of(),
                List.of(future, third, first, second));
        RecordingBridge bridge = new RecordingBridge();
        PacketScheduler scheduler = new PacketScheduler(
                clock,
                data,
                bridge,
                new NoopSchedulerListener());
        scheduler.runOnce(2_000_000_000L);

        assertEquals(List.of(first, second, third), bridge.frames());

        scheduler.runOnce(3_000_000_000L);

        assertEquals(List.of(first, second, third, future), bridge.frames());
    }

    @Test
    void incrementalSeekWithoutFramesKeepsTheCursor() {
        RawPacketFrame alreadyApplied = frame(2_000_000_000L, 2L, 1);
        RecordingBridge bridge = new RecordingBridge();
        bridge.shownAt(new ShownPosition(2_000_000_000L, FrameCursor.at(alreadyApplied)));
        SeekEngine engine = new SeekEngine(
                ReplayIndex.of(List.of(new SeekPoint(0L, 0, 0, 0L, true)), List.of()),
                Duration.ofSeconds(20L),
                new FakePlaybackData(List.of(), List.of(alreadyApplied)),
                bridge,
                Runnable::run);

        engine.seekTo(Duration.ofSeconds(3L), PlaybackSpeed.NORMAL, false, true, () -> true)
                .toCompletableFuture()
                .join();

        assertEquals(
                new ShownPosition(3_000_000_000L, FrameCursor.at(alreadyApplied)),
                bridge.shownPosition());
        assertEquals(List.of(), bridge.calls);
    }

    @Test
    void incrementalSeekWithoutFramesDoesNotReplayAlreadyAppliedFrames() {
        AtomicLong nowNanos = new AtomicLong();
        PlaybackClock clock = new PlaybackClock(
                20_000_000_000L,
                PlaybackSpeed.NORMAL,
                nowNanos::get);
        RawPacketFrame applied = frame(2_000_000_000L, 2L, 1);
        RawPacketFrame next = frame(3_000_000_000L, 3L, 1);
        RecordingBridge bridge = new RecordingBridge();
        PacketScheduler scheduler = new PacketScheduler(
                clock,
                new FakePlaybackData(List.of(), List.of(applied, next)),
                bridge,
                new NoopSchedulerListener());
        bridge.shownAt(new ShownPosition(2_000_000_000L, FrameCursor.at(applied)));
        clock.play(0L);

        scheduler.runOnce(3_000_000_000L);

        assertEquals(List.of(next), bridge.frames());
    }

    @Test
    void fullRebuildWithoutDeltasDoesNotReplayFramesAtTheCheckpointTime() {
        AtomicLong nowNanos = new AtomicLong();
        PlaybackClock clock = new PlaybackClock(
                20_000_000_000L,
                PlaybackSpeed.NORMAL,
                nowNanos::get);
        RawPacketFrame checkpointTime = frame(5_000_000_000L, 5L, 1);
        RawPacketFrame later = frame(6_000_000_000L, 6L, 1);
        RecordingBridge bridge = new RecordingBridge();
        PacketScheduler scheduler = new PacketScheduler(
                clock,
                new FakePlaybackData(List.of(), List.of(checkpointTime, later)),
                bridge,
                new NoopSchedulerListener());
        bridge.shownAt(new ShownPosition(5_000_000_000L, FrameCursor.afterAllAt(5_000_000_000L)));
        clock.play(0L);

        scheduler.runOnce(6_000_000_000L);

        assertEquals(List.of(later), bridge.frames());
    }

    @Test
    void schedulerReportsQueriesAndEmissionToTheMeasurements() {
        AtomicLong nowNanos = new AtomicLong();
        PlaybackClock clock = new PlaybackClock(20_000_000_000L, PlaybackSpeed.NORMAL, nowNanos::get);
        clock.play(nowNanos.get());
        FakePlaybackData data = new FakePlaybackData(
                List.of(),
                List.of(frame(0L, 1, 1), frame(500_000_000L, 1, 2), frame(3_000_000_000L, 3, 1)));
        List<String> reports = new java.util.ArrayList<>();
        PacketScheduler scheduler = new PacketScheduler(
                clock,
                data,
                new RecordingBridge(),
                new NoopSchedulerListener(),
                PlaybackBufferOptions.builder().build(),
                new dev.voldechse.replayframework.core.playback.metrics.PlaybackObserver() {
                    @Override
                    public void framesQueried(long nanos, int frames) {
                        reports.add("query " + frames);
                    }

                    @Override
                    public void framesEmitted(int count, long lagNanos) {
                        reports.add("sent " + count + " lag " + lagNanos);
                    }
                });

        scheduler.runOnce(2_000_000_000L);

        assertEquals(List.of("query 2", "sent 2 lag 1500000000"), reports);
    }

    @Test
    void bufferingEndsOnceTheBufferHoldsEnoughEvenAfterAnOlderPrefetchSaidNo() {
        // #16: the last prefetch result said "not enough ahead", the loads
        // completed afterwards, and the position stands still while
        // buffering, so no new prefetch was asked for and playback hung.
        AtomicLong nowNanos = new AtomicLong();
        PlaybackClock clock = new PlaybackClock(20_000_000_000L, PlaybackSpeed.NORMAL, nowNanos::get);
        FakePlaybackData data = new FakePlaybackData(
                List.of(),
                List.of(frame(0L, 1, 1)),
                CompletableFuture.completedFuture(new PlaybackTimeline.BufferProgress(
                        Duration.ZERO, Duration.ofMillis(500L), false)));
        java.util.concurrent.atomic.AtomicInteger ready = new java.util.concurrent.atomic.AtomicInteger();
        PacketScheduler scheduler = new PacketScheduler(clock, data, new RecordingBridge(), new NoopSchedulerListener() {
            @Override
            public void onBufferReady() {
                ready.incrementAndGet();
            }
        });

        scheduler.runOnce(1_000_000_000L);

        assertEquals(1, ready.get(), "the buffer reports enough ahead, so playing resumes");
    }

    @Test
    void aViewerBehindTheTimelineBuffersAndResumesOnlyOnceItCaughtUp() {
        AtomicLong nowNanos = new AtomicLong();
        PlaybackClock clock = new PlaybackClock(20_000_000_000L, PlaybackSpeed.NORMAL, nowNanos::get);
        clock.play(nowNanos.get());
        RawPacketFrame due = frame(500_000_000L, 1, 1);
        FakePlaybackData data = new FakePlaybackData(
                List.of(),
                List.of(due),
                CompletableFuture.completedFuture(new PlaybackTimeline.BufferProgress(
                        Duration.ZERO, Duration.ofSeconds(3L), true)));
        java.util.concurrent.atomic.AtomicReference<dev.voldechse.replayframework.adapter.playback.OutboundBacklog>
                backlog = new java.util.concurrent.atomic.AtomicReference<>(
                        new dev.voldechse.replayframework.adapter.playback.OutboundBacklog(40, Duration.ofMillis(1_200L)));
        RecordingBridge bridge = new RecordingBridge() {
            @Override
            public dev.voldechse.replayframework.adapter.playback.OutboundBacklog outboundBacklog() {
                return backlog.get();
            }
        };
        List<String> events = new ArrayList<>();
        PacketScheduler scheduler = new PacketScheduler(clock, data, bridge, new NoopSchedulerListener() {
            @Override
            public void onBuffering(dev.voldechse.replayframework.core.playback.metrics.PlaybackObserver.BufferingCause cause) {
                events.add("buffering " + cause);
                clock.pause(nowNanos.get());
            }

            @Override
            public void onBufferReady() {
                events.add("ready");
            }
        }, PlaybackBufferOptions.builder().maximumOutboundDelay(Duration.ofSeconds(1L)).build(),
                dev.voldechse.replayframework.core.playback.metrics.PlaybackObserver.NONE);

        scheduler.runOnce(1_000_000_000L);
        assertEquals(List.of("buffering VIEWER"), events, "the viewer's oldest packet waited 1.2 s");
        assertEquals(List.of(), bridge.frames(), "nothing more is sent to a viewer that is behind");

        backlog.set(new dev.voldechse.replayframework.adapter.playback.OutboundBacklog(3, Duration.ofMillis(100L)));
        scheduler.runOnce(1_000_000_000L);
        assertEquals(List.of("buffering VIEWER"), events, "the data is there, but the viewer still has a backlog");

        backlog.set(dev.voldechse.replayframework.adapter.playback.OutboundBacklog.EMPTY);
        scheduler.runOnce(1_000_000_000L);
        assertEquals(List.of("buffering VIEWER", "ready"), events);
    }

    @Test
    void schedulerDoesNotSendFramesBeforeTheirRangeLoads() {
        AtomicLong nowNanos = new AtomicLong();
        PlaybackClock clock = new PlaybackClock(
                20_000_000_000L,
                PlaybackSpeed.NORMAL,
                nowNanos::get);
        clock.play(nowNanos.get());
        RawPacketFrame due = frame(1_000_000_000L, 1, 1);
        CompletableFuture<PlaybackTimeline.BufferProgress> availability = new CompletableFuture<>();
        FakePlaybackData data = new FakePlaybackData(
                List.of(),
                List.of(due),
                availability);
        RecordingBridge bridge = new RecordingBridge();
        PacketScheduler scheduler = new PacketScheduler(
                clock,
                data,
                bridge,
                new NoopSchedulerListener());

        scheduler.runOnce(1_000_000_000L);
        assertEquals(List.of(), bridge.frames());

        availability.complete(new PlaybackTimeline.BufferProgress(
                Duration.ZERO,
                Duration.ofSeconds(3L), true));
        scheduler.runOnce(1_000_000_000L);

        assertEquals(List.of(due), bridge.frames());
    }

    @Test
    void preparationBuildsInitialViewAndPausePreservesTimelineState() {
        AtomicLong nowNanos = new AtomicLong();
        Duration duration = Duration.ofSeconds(20L);
        RawPacketFrame initial = frame(0L, 1, 1);
        FakePlaybackData data = new FakePlaybackData(List.of(initial), List.of());
        RecordingBridge bridge = new RecordingBridge();
        PlaybackTimeline timeline = new PlaybackTimeline(
                duration,
                ReplayIndex.of(List.of(new SeekPoint(0L, 0, 0, 0L, true)), List.of()),
                data,
                bridge,
                PlaybackBufferOptions.builder()
                        .minimumResumeBuffer(Duration.ofSeconds(1L))
                        .build(),
                Runnable::run,
                nowNanos::get);

        assertEquals(PlaybackStatus.PAUSED, timeline.prepare().toCompletableFuture().join().status());
        assertEquals(List.of("reset", initial), bridge.calls);

        timeline.play();
        nowNanos.set(1_000_000_000L);
        timeline.runSchedulerOnce(nowNanos.get());
        assertEquals(PlaybackStatus.PLAYING, timeline.snapshot().status());

        timeline.pause();
        assertEquals(PlaybackStatus.PAUSED, timeline.snapshot().status());
        timeline.closeAsync().toCompletableFuture().join();
    }

    @Test
    void theViewersClientRunsOnlyWhileThePlaybackPlaysAndAtItsSpeed() {
        AtomicLong nowNanos = new AtomicLong();
        FakePlaybackData data = new FakePlaybackData(List.of(frame(0L, 0L, 0)), List.of());
        RecordingBridge bridge = new RecordingBridge();
        PlaybackTimeline timeline = new PlaybackTimeline(
                Duration.ofSeconds(20L),
                ReplayIndex.of(List.of(new SeekPoint(0L, 0, 0, 0L, true)), List.of()),
                data,
                bridge,
                PlaybackBufferOptions.builder().minimumResumeBuffer(Duration.ofSeconds(1L)).build(),
                Runnable::run,
                nowNanos::get);

        timeline.prepare().toCompletableFuture().join();
        assertEquals(List.of("false@NORMAL"), bridge.distinctSimulations());

        timeline.play();
        nowNanos.set(1_000_000_000L);
        timeline.runSchedulerOnce(nowNanos.get());
        assertEquals("true@NORMAL", bridge.lastSimulation());

        timeline.speed(PlaybackSpeed.DOUBLE);
        assertEquals("true@DOUBLE", bridge.lastSimulation());

        timeline.pause();
        assertEquals("false@DOUBLE", bridge.lastSimulation());

        timeline.seekTo(Duration.ofSeconds(2L)).toCompletableFuture().join();
        assertEquals("false@DOUBLE", bridge.lastSimulation());

        int before = bridge.simulations.size();
        timeline.closeAsync().toCompletableFuture().join();
        assertEquals(before, bridge.simulations.size());
    }

    @Test
    void preparedTimelineUsesIncrementalForwardSeekWithoutSecondReset() {
        AtomicLong nowNanos = new AtomicLong();
        Duration duration = Duration.ofSeconds(20L);
        FakePlaybackData data = new FakePlaybackData(
                List.of(frame(0L, 0L, 0)),
                List.of(frame(3_000_000_000L, 3L, 1)));
        RecordingBridge bridge = new RecordingBridge();
        PlaybackTimeline timeline = new PlaybackTimeline(
                duration,
                ReplayIndex.of(List.of(new SeekPoint(0L, 0, 0, 0L, true)), List.of()),
                data,
                bridge,
                PlaybackBufferOptions.builder().build(),
                Runnable::run,
                nowNanos::get);

        timeline.prepare().toCompletableFuture().join();
        timeline.seekTo(Duration.ofSeconds(5L)).toCompletableFuture().join();

        assertEquals(1L, bridge.calls.stream().filter("reset"::equals).count());
        assertEquals(Duration.ofSeconds(5L), timeline.snapshot().position());
        timeline.closeAsync().toCompletableFuture().join();
    }

    @Test
    void supersedingSeekInvalidatesIncrementalSceneAndForcesFullRebuild() {
        AtomicLong nowNanos = new AtomicLong();
        Duration duration = Duration.ofSeconds(20L);
        FakePlaybackData data = new FakePlaybackData(
                List.of(frame(0L, 0L, 0)),
                List.of(frame(3_000_000_000L, 3L, 1)));
        RecordingBridge bridge = new RecordingBridge();
        PlaybackTimeline timeline = new PlaybackTimeline(
                duration,
                ReplayIndex.of(List.of(new SeekPoint(0L, 0, 0, 0L, true)), List.of()),
                data,
                bridge,
                PlaybackBufferOptions.builder().build(),
                Runnable::run,
                nowNanos::get);

        timeline.prepare().toCompletableFuture().join();
        bridge.holdNextIdle();
        CompletionStage<?> superseded = timeline.seekTo(Duration.ofSeconds(4L));
        CompletionStage<?> replacement = timeline.seekTo(Duration.ofSeconds(5L));

        replacement.toCompletableFuture().join();
        superseded.toCompletableFuture().join();
        assertEquals(1, bridge.discardCount);
        assertEquals(2L, bridge.calls.stream().filter("reset"::equals).count());
        timeline.closeAsync().toCompletableFuture().join();
    }

    @Test
    void bufferingFreezesPositionUntilDataIsReady() {
        AtomicLong nowNanos = new AtomicLong();
        Duration duration = Duration.ofSeconds(20L);
        RawPacketFrame initial = frame(0L, 1, 1);
        CompletableFuture<PlaybackTimeline.BufferProgress> availability =
                CompletableFuture.completedFuture(new PlaybackTimeline.BufferProgress(
                        Duration.ZERO,
                        Duration.ofSeconds(20L), true));
        FakePlaybackData data = new FakePlaybackData(List.of(initial), List.of(), availability);
        RecordingBridge bridge = new RecordingBridge();
        PlaybackTimeline timeline = new PlaybackTimeline(
                duration,
                ReplayIndex.of(List.of(new SeekPoint(0L, 0, 0, 0L, true)), List.of()),
                data,
                bridge,
                PlaybackBufferOptions.builder().build(),
                Runnable::run,
                nowNanos::get);

        timeline.prepare().toCompletableFuture().join();
        CompletableFuture<PlaybackTimeline.BufferProgress> pending = new CompletableFuture<>();
        data.setAvailability(pending);
        timeline.play();
        nowNanos.set(1_000_000_000L);
        timeline.runSchedulerOnce(nowNanos.get());

        Duration frozenPosition = timeline.snapshot().position();
        nowNanos.set(5_000_000_000L);
        assertEquals(PlaybackStatus.BUFFERING, timeline.snapshot().status());
        assertEquals(frozenPosition, timeline.snapshot().position());

        pending.complete(new PlaybackTimeline.BufferProgress(
                Duration.ZERO,
                Duration.ofSeconds(20L), true));
        timeline.runSchedulerOnce(nowNanos.get());

        assertEquals(PlaybackStatus.PLAYING, timeline.snapshot().status());
        assertEquals(frozenPosition, timeline.snapshot().position());
        timeline.closeAsync().toCompletableFuture().join();
    }

    private static RawPacketFrame frame(long elapsedNanos, long serverTick, int sequence) {
        return new RawPacketFrame(
                elapsedNanos,
                serverTick,
                sequence,
                PacketPhase.PLAY,
                1,
                PacketPayload.copyOf(new byte[] {(byte) sequence}));
    }

    private static class RecordingBridge extends StubPlaybackBridge {
        private final List<Object> calls = new ArrayList<>();
        private final List<PlaybackEmissionMode> batchModes = new ArrayList<>();
        private final List<Integer> batchSizes = new ArrayList<>();
        private CompletableFuture<Void> heldIdle;
        private CompletableFuture<Void> activeIdle;
        private int discardCount;
        private final List<String> simulations = new ArrayList<>();

        @Override
        public void simulate(boolean running, PlaybackSpeed speed) {
            simulations.add(running + "@" + speed);
        }

        String lastSimulation() {
            return simulations.getLast();
        }

        List<String> distinctSimulations() {
            return simulations.stream().distinct().toList();
        }

        @Override

        public void setIdentityContext(dev.voldechse.replayframework.adapter.playback.PlaybackIdentityContext context) {

            java.util.Objects.requireNonNull(context);

        }



        @Override
        protected void deliver(List<RawPacketFrame> frames, PlaybackEmissionMode mode) {
            if (mode == PlaybackEmissionMode.RECONSTRUCTION && !frames.isEmpty()) {
                batchModes.add(mode);
                batchSizes.add(frames.size());
            }
            calls.addAll(frames);
        }

        @Override
        protected void resetView() {
            calls.add("reset");
        }

        @Override
        public CompletionStage<Void> awaitOutboundIdle() {
            if (heldIdle == null) {
                return CompletableFuture.completedFuture(null);
            }
            activeIdle = heldIdle;
            heldIdle = null;
            return activeIdle;
        }

        @Override
        public void discardQueuedReplayPackets() {
            discardCount++;
            if (activeIdle != null) {
                activeIdle.completeExceptionally(new java.util.concurrent.CancellationException(
                        "superseded by test seek"));
                activeIdle = null;
            }
        }

        @Override
        public void close() {
            calls.add("close");
        }

        private List<RawPacketFrame> frames() {
            return calls.stream()
                    .filter(RawPacketFrame.class::isInstance)
                    .map(RawPacketFrame.class::cast)
                    .toList();
        }

        private void holdNextIdle() {
            heldIdle = new CompletableFuture<>();
        }
    }

    private static class NoopSchedulerListener implements PacketScheduler.Listener {
        @Override
        public void onBuffering(dev.voldechse.replayframework.core.playback.metrics.PlaybackObserver.BufferingCause cause) {
        }

        @Override
        public void onBufferReady() {
        }

        @Override
        public boolean shouldContinueBuffering() {
            return true;
        }

        @Override
        public void onEnded() {
        }

        @Override
        public void onFailure(Throwable failure) {
            throw new AssertionError(failure);
        }
    }

    private static final class FakePlaybackData implements PlaybackTimeline.PlaybackData {
        private final List<RawPacketFrame> checkpointFrames;
        private final List<RawPacketFrame> deltaFrames;
        private volatile CompletableFuture<PlaybackTimeline.BufferProgress> availability;
        private volatile BarrierTimeline.Barrier requestedBoundary;

        private FakePlaybackData(
                List<RawPacketFrame> checkpointFrames,
                List<RawPacketFrame> deltaFrames) {
            this(
                    checkpointFrames,
                    deltaFrames,
                    CompletableFuture.completedFuture(new PlaybackTimeline.BufferProgress(
                            Duration.ZERO,
                            Duration.ofSeconds(20L), true)));
        }

        private FakePlaybackData(
                List<RawPacketFrame> checkpointFrames,
                List<RawPacketFrame> deltaFrames,
                CompletableFuture<PlaybackTimeline.BufferProgress> availability) {
            this.checkpointFrames = List.copyOf(checkpointFrames);
            this.deltaFrames = List.copyOf(deltaFrames);
            this.availability = availability;
        }

        private void setAvailability(CompletableFuture<PlaybackTimeline.BufferProgress> availability) {
            this.availability = availability;
        }

        @Override
        public CompletionStage<PlaybackTimeline.BufferProgress> ensureAvailable(
                Duration position,
                PlaybackSpeed speed,
                dev.voldechse.replayframework.core.playback.buffer.PrefetchPlanner.Direction direction) {
            return availability;
        }

        @Override
        public CompletionStage<List<RawPacketFrame>> checkpointFrames(BarrierTimeline.Barrier point) {
            return CompletableFuture.completedFuture(checkpointFrames);
        }

        @Override
        public CompletionStage<List<RawPacketFrame>> framesBetween(
                Duration startInclusive,
                Duration endExclusive) {
            long startNanos = startInclusive.toNanos();
            long endNanos = endExclusive.toNanos();
            return availability.thenApply(ignored -> deltaFrames.stream()
                    .filter(frame -> frame.elapsedNanos() >= startNanos)
                    .filter(frame -> frame.elapsedNanos() < endNanos)
                    .toList());
        }

        @Override
        public CompletionStage<List<RawPacketFrame>> framesAfter(
                BarrierTimeline.Barrier checkpoint,
                Duration endExclusive) {
            requestedBoundary = checkpoint;
            long endNanos = endExclusive.toNanos();
            return availability.thenApply(ignored -> deltaFrames.stream()
                    .filter(frame -> frame.elapsedNanos() < endNanos)
                    .toList());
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
    }
}
