package dev.voldechse.replayframework.core.playback.timeline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.playback.viewer.OutboundBacklog;
import dev.voldechse.replayframework.api.playback.PlaybackEndReason;
import dev.voldechse.replayframework.api.playback.PlaybackSnapshot;
import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.api.playback.PlaybackStatus;
import dev.voldechse.replayframework.core.async.OwnerThread;
import dev.voldechse.replayframework.core.async.TestOwner;
import dev.voldechse.replayframework.core.playback.metrics.PlaybackObserver;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class PlaybackTimelineTest {

    private static final long SECOND = 1_000_000_000L;

    private final AtomicLong now = new AtomicLong();
    private final TestOwner owner = new TestOwner();
    private final TestViewer viewer = new TestViewer();
    private final List<String> events = new ArrayList<>();

    @Test
    void preparingShowsTheBeginningAndThePlaybackStands() {
        RawPacketFrame initial = frame(0L, 1, 1);
        PlaybackTimeline timeline = timeline(data(List.of(initial), List.of()));
        assertEquals(PlaybackStatus.PREPARING, timeline.snapshot().status());

        PlaybackSnapshot prepared = join(timeline.prepare());

        assertEquals(PlaybackStatus.PAUSED, prepared.status());
        assertEquals(Duration.ZERO, prepared.position());
        assertEquals(TestTimelines.DURATION, prepared.bufferedAhead());
        assertEquals(List.of("reset", initial), viewer.shown);
        assertEquals(List.of("BUFFERING", "buffer", "PAUSED"), events.stream().distinct().toList());
    }

    @Test
    void playingShowsWhatIsDueAndPausingKeepsThePosition() {
        RawPacketFrame due = frame(SECOND, 20, 0);
        RawPacketFrame later = frame(3L * SECOND, 60, 0);
        PlaybackTimeline timeline = prepared(data(List.of(), List.of(due, later)));

        timeline.play();
        assertEquals(PlaybackStatus.PLAYING, timeline.snapshot().status());
        passAt(2L * SECOND);
        assertEquals(List.of(due), viewer.frames());

        timeline.pause();
        now.set(9L * SECOND);
        owner.pass();
        assertEquals(PlaybackStatus.PAUSED, timeline.snapshot().status());
        assertEquals(Duration.ofSeconds(2L), timeline.snapshot().position());
        assertEquals(List.of(due), viewer.frames());

        timeline.play();
        passAt(10L * SECOND);
        assertEquals(List.of(due, later), viewer.frames());
    }

    @Test
    void theViewersClientRunsOnlyWhileTheReplayPlaysAndAtItsSpeed() {
        PlaybackTimeline timeline = prepared(data(List.of(), List.of()));
        assertEquals(Set.of("false@NORMAL"), Set.copyOf(viewer.simulations));

        timeline.play();
        assertEquals("true@NORMAL", viewer.simulations.getLast());
        timeline.speed(PlaybackSpeed.DOUBLE);
        assertEquals("true@DOUBLE", viewer.simulations.getLast());
        timeline.pause();
        assertEquals("false@DOUBLE", viewer.simulations.getLast());
        join(timeline.seekTo(Duration.ofSeconds(2L)));
        assertEquals("false@DOUBLE", viewer.simulations.getLast());

        int before = viewer.simulations.size();
        join(timeline.close(PlaybackEndReason.CLOSED));
        assertEquals(before, viewer.simulations.size());
    }

    @Test
    void aSpeedChangeKeepsThePositionAndLoadsForTheNewSpeed() {
        TestData data = data(List.of(), List.of());
        PlaybackTimeline timeline = prepared(data);
        timeline.play();
        passAt(4L * SECOND);
        int moves = data.moves.size();

        timeline.speed(PlaybackSpeed.QUADRUPLE);
        timeline.speed(PlaybackSpeed.QUADRUPLE);

        assertEquals(1, events.stream().filter("speed QUADRUPLE"::equals).count());
        assertEquals(moves + 1, data.moves.size());
        now.set(5L * SECOND);
        assertEquals(Duration.ofSeconds(8L), timeline.snapshot().position());
    }

    @Test
    void aSeekForwardMovesTheSceneOnWithoutBuildingItAgain() {
        RawPacketFrame between = frame(3L * SECOND, 3L, 1);
        PlaybackTimeline timeline = prepared(data(List.of(frame(0L, 0L, 0)), List.of(between)));

        PlaybackSnapshot reached = join(timeline.seekTo(Duration.ofSeconds(5L)));

        assertEquals(Duration.ofSeconds(5L), reached.position());
        assertEquals(PlaybackStatus.PAUSED, reached.status());
        assertEquals(1L, viewer.rebuilds());
        assertEquals(between, viewer.frames().getLast());
        assertTrue(events.contains("seeked PT5S"));
    }

    @Test
    void aSeekThatReplacesAnotherDropsWhatWasQueuedAndBuildsTheSceneAgain() {
        PlaybackTimeline timeline = prepared(data(List.of(frame(0L, 0L, 0)), List.of(frame(3L * SECOND, 3L, 1))));
        viewer.slow = true;

        CompletableFuture<PlaybackSnapshot> replaced = future(timeline.seekTo(Duration.ofSeconds(4L)));
        CompletableFuture<PlaybackSnapshot> last = future(timeline.seekTo(Duration.ofSeconds(5L)));

        assertTrue(replaced.isDone(), "whoever asked first hears that it is over");
        assertFalse(last.isDone());
        viewer.take();
        viewer.take();
        assertEquals(Duration.ofSeconds(5L), last.join().position());
        assertEquals(1, viewer.discards);
        assertEquals(2L, viewer.rebuilds());
    }

    @Test
    void aSeekIsAnsweredOnceTheViewerTookTheNewScene() {
        PlaybackTimeline timeline = prepared(data(List.of(), List.of()));
        viewer.slow = true;

        CompletableFuture<PlaybackSnapshot> answer = future(timeline.seekTo(Duration.ofSeconds(4L)));
        viewer.take();
        assertFalse(answer.isDone(), "the scene is on its way");
        assertEquals(PlaybackStatus.BUFFERING, timeline.snapshot().status());

        viewer.take();
        assertEquals(PlaybackStatus.PAUSED, answer.join().status());
    }

    @Test
    void whatIsAskedForDuringASeekCountsAfterIt() {
        PlaybackTimeline timeline = prepared(data(List.of(), List.of()));
        viewer.slow = true;
        CompletableFuture<PlaybackSnapshot> first = future(timeline.seekTo(Duration.ofSeconds(4L)));
        timeline.play();
        viewer.take();
        viewer.take();
        assertEquals(PlaybackStatus.PLAYING, first.join().status());

        CompletableFuture<PlaybackSnapshot> second = future(timeline.seekTo(Duration.ofSeconds(2L)));
        timeline.pause();
        viewer.take();
        viewer.take();
        assertEquals(PlaybackStatus.PAUSED, second.join().status());
    }

    @Test
    void seeksAreRelativeToThePositionAndEndWithinTheReplay() {
        PlaybackTimeline timeline = prepared(data(List.of(), List.of()));
        join(timeline.seekTo(Duration.ofSeconds(5L)));

        assertEquals(Duration.ofSeconds(7L), join(timeline.seekBy(Duration.ofSeconds(2L))).position());
        assertEquals(Duration.ofSeconds(4L), join(timeline.seekBy(Duration.ofSeconds(-3L))).position());
        assertEquals(Duration.ZERO, join(timeline.seekBy(Duration.ofSeconds(Long.MIN_VALUE))).position());
        assertEquals(TestTimelines.DURATION, join(timeline.seekBy(Duration.ofSeconds(Long.MAX_VALUE))).position());
        assertEquals(Duration.ZERO, join(timeline.seekTo(Duration.ofSeconds(-9L))).position());
    }

    @Test
    void missingFramesHoldThePositionUntilTheyArrive() {
        RawPacketFrame due = frame(SECOND, 20, 0);
        TestData data = data(List.of(), List.of(due));
        PlaybackTimeline timeline = prepared(data);
        timeline.play();
        data.loaded = false;

        passAt(SECOND);
        now.set(5L * SECOND);
        assertEquals(PlaybackStatus.BUFFERING, timeline.snapshot().status());
        assertEquals(Duration.ofSeconds(1L), timeline.snapshot().position());
        assertEquals(List.of(), viewer.frames());
        assertTrue(events.contains("waits for DATA"));

        data.loaded = true;
        owner.pass();
        assertEquals(PlaybackStatus.PLAYING, timeline.snapshot().status());
        assertEquals(Duration.ofSeconds(1L), timeline.snapshot().position());
        assertEquals(List.of(due), viewer.frames());
    }

    @Test
    void aPlaybackThatCannotStartYetWaitsAndStartsByItself() {
        TestData data = data(List.of(), List.of());
        PlaybackTimeline timeline = prepared(data);
        data.loaded = false;

        timeline.play();
        assertEquals(PlaybackStatus.BUFFERING, timeline.snapshot().status());
        data.loaded = true;
        owner.pass();

        assertEquals(PlaybackStatus.PLAYING, timeline.snapshot().status());
        assertFalse(events.contains("waits for DATA"), "only a playing replay is held up");
    }

    @Test
    void aViewerThatFallsBehindIsSentNothingMoreUntilItTookEverything() {
        RawPacketFrame due = frame(SECOND, 20, 0);
        PlaybackTimeline timeline = prepared(data(List.of(), List.of(due)));
        timeline.play();
        viewer.backlog = new OutboundBacklog(40, Duration.ofMillis(1_200L));

        passAt(SECOND);
        assertEquals(PlaybackStatus.BUFFERING, timeline.snapshot().status());
        assertEquals(List.of(), viewer.frames());
        assertTrue(events.contains("waits for VIEWER"));

        viewer.backlog = new OutboundBacklog(3, Duration.ofMillis(100L));
        passAt(2L * SECOND);
        assertEquals(PlaybackStatus.BUFFERING, timeline.snapshot().status());

        viewer.backlog = OutboundBacklog.EMPTY;
        passAt(3L * SECOND);
        assertEquals(PlaybackStatus.PLAYING, timeline.snapshot().status());
        assertEquals(List.of(due), viewer.frames());
        assertEquals(Duration.ofSeconds(1L), timeline.snapshot().position());
    }

    @Test
    void theEndIsAStateAndNotTheEndOfTheSession() {
        PlaybackTimeline timeline = prepared(data(List.of(), List.of(frame(19L * SECOND, 1, 1))));
        timeline.play();
        passAt(30L * SECOND);

        assertEquals(PlaybackStatus.ENDED, timeline.snapshot().status());
        assertEquals(TestTimelines.DURATION, timeline.snapshot().position());
        assertEquals(1, viewer.frames().size());
        timeline.play();
        assertEquals(PlaybackStatus.ENDED, timeline.snapshot().status());

        assertEquals(PlaybackStatus.PAUSED, join(timeline.restart()).status());
        assertEquals(PlaybackStatus.ENDED, join(timeline.seekTo(TestTimelines.DURATION)).status());
        assertTrue(events.stream().noneMatch(event -> event.startsWith("completed")));
    }

    @Test
    void closingFreesEverythingOnceAndThenReportsTheEnd() {
        TestData data = data(List.of(), List.of());
        PlaybackTimeline timeline = prepared(data);
        viewer.slow = true;
        CompletableFuture<PlaybackSnapshot> running = future(timeline.seekTo(Duration.ofSeconds(4L)));

        PlaybackSnapshot closed = join(timeline.close(PlaybackEndReason.CLOSED));
        join(timeline.close(PlaybackEndReason.CLOSED));

        assertEquals(PlaybackStatus.CLOSED, closed.status());
        assertEquals(PlaybackStatus.CLOSED, running.join().status(), "a seek that will not end is answered");
        assertEquals(1, data.closes);
        assertEquals(1, viewer.closes);
        assertEquals(List.of("CLOSED", "data", "completed CLOSED null"), events.subList(events.size() - 3, events.size()));
        assertTrue(owner.over());
        assertInstanceOf(IllegalStateException.class, failure(timeline.seekTo(Duration.ZERO)));
        timeline.play();
        assertEquals(PlaybackStatus.CLOSED, timeline.snapshot().status());
    }

    @Test
    void closingNowReportsTheEndBeforeAnythingIsFreed() {
        TestData data = data(List.of(), List.of());
        PlaybackTimeline timeline = prepared(data);
        owner.suspend();

        CompletableFuture<PlaybackSnapshot> closed =
                future(timeline.closeNow(PlaybackEndReason.VIEWER_DISCONNECTED));

        assertEquals("completed VIEWER_DISCONNECTED null", events.getLast());
        assertEquals(PlaybackStatus.CLOSED, timeline.snapshot().status());
        assertEquals(0, data.closes);
        assertFalse(closed.isDone());

        owner.resume();
        assertEquals(PlaybackStatus.CLOSED, closed.join().status());
        assertEquals(1, data.closes);
        assertEquals(1, events.stream().filter(event -> event.startsWith("completed")).count());
    }

    @Test
    void nothingChangesAfterTheEndAlthoughCommandsWereWaiting() {
        PlaybackTimeline timeline = prepared(data(List.of(), List.of()));
        owner.suspend();
        timeline.play();
        CompletableFuture<PlaybackSnapshot> seeking = future(timeline.seekTo(Duration.ofSeconds(3L)));
        timeline.closeNow(PlaybackEndReason.RUNTIME_SHUTDOWN);
        List<String> ended = List.copyOf(events);

        owner.resume();

        assertEquals(PlaybackStatus.CLOSED, timeline.snapshot().status());
        assertInstanceOf(IllegalStateException.class, failure(seeking));
        ended.forEach(event -> assertTrue(events.contains(event)));
        assertEquals(ended.size() + 1, events.size(), "only the data is freed: " + events);
    }

    @Test
    void aSceneThatCannotBeReadFailsThePlayback() {
        IOException damage = new IOException("the segment is damaged");
        TestData data = new TestData(TestTimelines.DURATION, List.of(), List.of()) {
            @Override
            public Callable<Excerpt> read(long startNanos, long endNanos) {
                return () -> {
                    throw damage;
                };
            }
        };
        PlaybackTimeline timeline = timeline(data);
        join(timeline.prepare());

        assertSame(damage, failure(timeline.seekTo(Duration.ofSeconds(4L))));

        assertEquals(PlaybackStatus.FAILED, timeline.snapshot().status());
        assertEquals(1, data.closes);
        assertEquals("completed FAILED the segment is damaged", events.getLast());
    }

    @Test
    void framesThatCannotBeReadFailThePlaybackOnceTheyAreDue() {
        TestData data = data(List.of(), List.of());
        PlaybackTimeline timeline = prepared(data);
        timeline.play();
        data.unreadable = new CompletionException(new IOException("gone"));

        passAt(SECOND);

        assertEquals(PlaybackStatus.FAILED, timeline.snapshot().status());
        assertEquals("completed FAILED gone", events.getLast());
    }

    @Test
    void anErrorOfTheViewersConnectionFailsThePlayback() {
        TestData data = data(List.of(), List.of());
        PlaybackTimeline timeline = prepared(data);

        timeline.failFromBridge(new IllegalStateException("the pipeline is gone"));
        timeline.failFromBridge(new IllegalStateException("and again"));

        assertEquals(PlaybackStatus.FAILED, timeline.snapshot().status());
        assertEquals(1, events.stream().filter(event -> event.startsWith("completed")).count());
        assertEquals(PlaybackStatus.FAILED, join(timeline.close(PlaybackEndReason.CLOSED)).status());
        assertEquals(1, data.closes);
    }

    @Test
    void aListenerThatFailsDoesNotDisturbThePlayback() {
        PlaybackTimeline timeline = TestTimelines.timeline(
                data(List.of(), List.of()), viewer, owner, now::get, new PlaybackTimeline.Listener() {
                    @Override
                    public void onStatusChanged(PlaybackStatus previous, PlaybackStatus current, PlaybackSnapshot at) {
                        throw new IllegalStateException("listener");
                    }
                });

        join(timeline.prepare());
        timeline.play();

        assertEquals(PlaybackStatus.PLAYING, timeline.snapshot().status());
    }

    @Test
    void runsOnAThreadOfItsOwn() {
        TestData data = data(List.of(), List.of(frame(20_000_000L, 1, 1), frame(40_000_000L, 2, 1)));
        OwnerThread thread = new OwnerThread("playback", Thread::startVirtualThread);
        PlaybackTimeline timeline = TestTimelines.timeline(
                data, viewer, thread, System::nanoTime, TestTimelines.SILENT);
        join(timeline.prepare());

        timeline.play();
        long deadline = System.nanoTime() + 10L * SECOND;
        while (timeline.snapshot().position().toMillis() < 60L && System.nanoTime() < deadline) {
            Thread.onSpinWait();
        }

        assertEquals(PlaybackStatus.PAUSED, join(timeline.seekTo(Duration.ofSeconds(1L))
                .thenCompose(ignored -> {
                    timeline.pause();
                    return timeline.seekBy(Duration.ofSeconds(1L));
                })).status());
        assertEquals(PlaybackStatus.CLOSED, join(timeline.close(PlaybackEndReason.CLOSED)).status());
        assertEquals(2, viewer.frames().size());
        assertEquals(1, data.closes);
    }

    private void passAt(long nanos) {
        now.set(nanos);
        owner.pass();
    }

    private PlaybackTimeline prepared(TestData data) {
        PlaybackTimeline timeline = timeline(data);
        join(timeline.prepare());
        return timeline;
    }

    private PlaybackTimeline timeline(TestData data) {
        return new PlaybackTimeline(
                TestTimelines.DURATION, BarrierTimeline.ofTimes(List.of(0L)), data, viewer,
                TestTimelines.OPTIONS, owner, Runnable::run, now::get,
                new PlaybackTimeline.Listener() {
                    @Override
                    public void onStatusChanged(PlaybackStatus previous, PlaybackStatus current, PlaybackSnapshot at) {
                        events.add(current.name());
                    }

                    @Override
                    public void onSpeedChanged(PlaybackSpeed previous, PlaybackSpeed current, PlaybackSnapshot at) {
                        events.add("speed " + current);
                    }

                    @Override
                    public void onSeeked(Duration requested, PlaybackSnapshot at) {
                        events.add("seeked " + requested);
                    }

                    @Override
                    public void onBufferChanged(PlaybackSnapshot at) {
                        events.add("buffer");
                    }

                    @Override
                    public void onCompleted(PlaybackSnapshot at, PlaybackEndReason reason, Throwable failure) {
                        events.add("completed " + reason + " " + (failure == null ? null : failure.getMessage()));
                    }
                },
                new PlaybackObserver() {
                    @Override
                    public void bufferingCause(BufferingCause cause) {
                        events.add("waits for " + cause);
                    }
                });
    }

    /** Data that says when it is freed. */
    private TestData data(List<RawPacketFrame> checkpoint, List<RawPacketFrame> frames) {
        return new TestData(TestTimelines.DURATION, checkpoint, frames) {
            @Override
            public void close() {
                super.close();
                events.add("data");
            }
        };
    }

    private static <T> CompletableFuture<T> future(CompletionStage<T> stage) {
        return stage.toCompletableFuture();
    }

    private static <T> T join(CompletionStage<T> stage) {
        return future(stage).orTimeout(10L, TimeUnit.SECONDS).join();
    }

    private static Throwable failure(CompletionStage<?> stage) {
        return assertThrows(CompletionException.class, () -> join(stage)).getCause();
    }

    private static RawPacketFrame frame(long elapsedNanos, long serverTick, int sequence) {
        return TestTimelines.frame(elapsedNanos, serverTick, sequence);
    }
}
