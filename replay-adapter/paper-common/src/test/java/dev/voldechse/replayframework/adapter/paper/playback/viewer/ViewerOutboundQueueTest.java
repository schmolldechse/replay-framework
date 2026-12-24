package dev.voldechse.replayframework.adapter.paper.playback.viewer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.playback.viewer.OutboundBacklog;
import io.netty.channel.embedded.EmbeddedChannel;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;

class ViewerOutboundQueueTest {

    private final EmbeddedChannel channel = new EmbeddedChannel();
    private final List<String> ran = new ArrayList<>();
    private final List<Throwable> failures = new ArrayList<>();
    private int flushes;
    private boolean terminal;
    private boolean writable = true;
    private long now;

    private final ViewerOutboundQueue queue = new ViewerOutboundQueue(
            channel, () -> writable, () -> flushes++, () -> terminal, failures::add, () -> now);

    @Test
    void runsOperationsInOrderAndFlushesOncePerTurn() {
        queue.enqueue(List.of(() -> ran.add("a"), () -> ran.add("b")));
        queue.enqueue(List.of(() -> ran.add("c")));
        CompletableFuture<Void> idle = queue.awaitIdle().toCompletableFuture();

        channel.runPendingTasks();

        assertEquals(List.of("a", "b", "c"), ran);
        assertEquals(1, flushes);
        assertTrue(idle.isDone() && !idle.isCompletedExceptionally());
    }

    @Test
    void aLongQueueYieldsTheEventLoopBetweenTurns() {
        List<Runnable> operations = new ArrayList<>();
        for (int index = 0; index < ViewerOutboundQueue.MAX_OPERATIONS_PER_TURN + 5; index++) {
            operations.add(() -> ran.add("x"));
        }
        queue.enqueue(operations);
        assertEquals(ViewerOutboundQueue.MAX_OPERATIONS_PER_TURN + 5, queue.backlog().operations());

        channel.runPendingTasks();

        // The second turn ran as its own event-loop task, after the first flushed.
        assertEquals(ViewerOutboundQueue.MAX_OPERATIONS_PER_TURN + 5, ran.size());
        assertEquals(2, flushes);
        assertEquals(OutboundBacklog.EMPTY, queue.backlog());
    }

    @Test
    void stopsWhileTheConnectionIsNotWritableAndContinuesWhenItIs() {
        queue.enqueue(List.of(() -> {
            ran.add("a");
            writable = false;
        }, () -> ran.add("b"), () -> ran.add("c")));

        channel.runPendingTasks();

        assertEquals(List.of("a"), ran, "nothing more is written into a full write buffer");
        assertEquals(1, flushes, "what was written is flushed so the buffer drains");
        assertEquals(2, queue.backlog().operations());

        channel.runPendingTasks();
        assertEquals(List.of("a"), ran, "without a writability change the queue waits");

        writable = true;
        queue.connectionChanged();
        channel.runPendingTasks();

        assertEquals(List.of("a", "b", "c"), ran);
        assertEquals(OutboundBacklog.EMPTY, queue.backlog());
    }

    @Test
    void idleWaitsUntilTheConnectionIsWritableAgain() {
        queue.enqueue(List.of(() -> {
            ran.add("a");
            writable = false;
        }));
        CompletableFuture<Void> idle = queue.awaitIdle().toCompletableFuture();

        channel.runPendingTasks();
        assertEquals(List.of("a"), ran);
        assertFalse(idle.isDone(), "the write buffer still holds what was sent");

        writable = true;
        queue.connectionChanged();
        channel.runPendingTasks();

        assertTrue(idle.isDone() && !idle.isCompletedExceptionally());
    }

    @Test
    void theBacklogReportsHowLongTheOldestOperationWaited() {
        writable = false;
        now = 1_000_000L;
        queue.enqueue(List.of(() -> ran.add("a")));
        now = 2_000_000L;
        queue.enqueue(List.of(() -> ran.add("b")));
        channel.runPendingTasks();

        now = 501_000_000L;
        assertEquals(new OutboundBacklog(2, Duration.ofMillis(500)), queue.backlog());
    }

    @Test
    void discardingDropsWhatTheConnectionHasNotAccepted() {
        writable = false;
        queue.enqueue(List.of(() -> ran.add("old view")));
        channel.runPendingTasks();
        CompletableFuture<Void> superseded = queue.awaitIdle().toCompletableFuture();

        queue.clear(new IllegalStateException("superseded"));
        writable = true;
        queue.enqueue(List.of(() -> ran.add("new view")));
        queue.connectionChanged();
        channel.runPendingTasks();

        assertEquals(List.of("new view"), ran);
        assertTrue(superseded.isCompletedExceptionally());
    }

    @Test
    void aClosedConnectionDropsTheQueueAndFailsWaiters() {
        writable = false;
        queue.enqueue(List.of(() -> ran.add("a")));
        CompletableFuture<Void> idle = queue.awaitIdle().toCompletableFuture();
        channel.runPendingTasks();

        queue.connectionClosed();

        assertTrue(idle.isCompletedExceptionally());
        assertEquals(OutboundBacklog.EMPTY, queue.backlog());
        assertTrue(failures.isEmpty(), "a close is the viewer leaving, not a failure");
    }

    @Test
    void clearingDropsQueuedWorkAndFailsWaiters() {
        queue.enqueue(List.of(() -> ran.add("a")));
        CompletableFuture<Void> idle = queue.awaitIdle().toCompletableFuture();

        queue.clear(new IllegalStateException("superseded"));
        channel.runPendingTasks();

        assertTrue(ran.isEmpty());
        assertTrue(idle.isCompletedExceptionally());
    }

    @Test
    void aFailingOperationStopsTheQueueAndIsReported() {
        queue.enqueue(List.of(() -> { throw new IllegalStateException("broken"); }, () -> ran.add("b")));

        channel.runPendingTasks();

        assertTrue(ran.isEmpty());
        assertEquals(1, failures.size());
    }

    @Test
    void anEndedPlaybackAcceptsNoWork() {
        terminal = true;
        queue.enqueue(List.of(() -> ran.add("a")));

        channel.runPendingTasks();

        assertTrue(ran.isEmpty());
        assertTrue(queue.awaitIdle().toCompletableFuture().isCompletedExceptionally());
    }
}
