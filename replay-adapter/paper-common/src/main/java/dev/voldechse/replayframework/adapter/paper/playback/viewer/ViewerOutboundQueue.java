package dev.voldechse.replayframework.adapter.paper.playback.viewer;

import dev.voldechse.replayframework.adapter.playback.viewer.OutboundBacklog;
import io.netty.channel.Channel;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * The ordered queue of work for one viewer connection: replay frames to
 * send and view resets.
 *
 * <p>Operations run on the connection's event loop in the order they were
 * added, and only while the connection is writable. When its write buffer
 * passes the high water mark the queue flushes and stops. The connection's
 * next writability change continues it. What the connection did not accept
 * yet therefore waits here, where a superseding seek can discard it and the
 * playback can see how long it waits, and never piles up in the
 * connection's write buffer.</p>
 *
 * <p>One event-loop turn runs at most {@link #MAX_OPERATIONS_PER_TURN}
 * operations and ends with one flush, so a connection that accepts
 * everything still shares the event loop with the other connections on it.
 * Waiters for an idle queue complete once everything added before them ran
 * and the connection is writable again.</p>
 */
public final class ViewerOutboundQueue {

    /** The most operations one event-loop turn runs. */
    public static final int MAX_OPERATIONS_PER_TURN = 128;

    private final Channel channel;
    private final BooleanSupplier writable;
    private final Runnable flush;
    private final BooleanSupplier terminal;
    private final Consumer<Throwable> failures;
    private final LongSupplier nanoTime;
    private final Object lock = new Object();
    private final ArrayDeque<Operation> operations = new ArrayDeque<>();
    private final ArrayDeque<CompletableFuture<Void>> idleWaiters = new ArrayDeque<>();
    private boolean drainScheduled;

    /**
     * @param channel the viewer's connection, operations run on its event loop
     * @param writable whether the connection accepts more now
     * @param flush flushes what the operations wrote
     * @param terminal whether the playback ended, the queue then stops
     * @param failures receives a failed operation, the queue is cleared
     * @param nanoTime the clock that dates queued operations
     */
    public ViewerOutboundQueue(
            Channel channel,
            BooleanSupplier writable,
            Runnable flush,
            BooleanSupplier terminal,
            Consumer<Throwable> failures,
            LongSupplier nanoTime) {
        this.channel = Objects.requireNonNull(channel, "channel");
        this.writable = Objects.requireNonNull(writable, "writable");
        this.flush = Objects.requireNonNull(flush, "flush");
        this.terminal = Objects.requireNonNull(terminal, "terminal");
        this.failures = Objects.requireNonNull(failures, "failures");
        this.nanoTime = Objects.requireNonNull(nanoTime, "nanoTime");
    }

    /** Adds operations to the end of the queue. */
    public void enqueue(List<Runnable> added) {
        List<Runnable> accepted = List.copyOf(added);
        if (accepted.isEmpty()) {
            return;
        }
        long now = nanoTime.getAsLong();
        synchronized (lock) {
            if (terminal.getAsBoolean()) {
                return;
            }
            for (Runnable action : accepted) {
                operations.addLast(new Operation(action, now));
            }
        }
        scheduleDrain();
    }

    /**
     * Completes once every operation added before ran and the connection is
     * writable again.
     */
    public CompletionStage<Void> awaitIdle() {
        CompletableFuture<Void> result = new CompletableFuture<>();
        synchronized (lock) {
            if (terminal.getAsBoolean()) {
                result.completeExceptionally(new IllegalStateException("playback is no longer active"));
                return result;
            }
            idleWaiters.addLast(result);
        }
        scheduleDrain();
        return result;
    }

    /** Continues after the connection's writability changed. */
    public void connectionChanged() {
        scheduleDrain();
    }

    /** Drops everything after the connection closed. Waiting callers fail. */
    public void connectionClosed() {
        clear(new IllegalStateException("viewer connection closed"));
    }

    /** Returns what waits for the connection now. */
    public OutboundBacklog backlog() {
        synchronized (lock) {
            Operation oldest = operations.peekFirst();
            if (oldest == null) {
                return OutboundBacklog.EMPTY;
            }
            long waited = Math.max(0L, nanoTime.getAsLong() - oldest.enqueuedAt());
            return new OutboundBacklog(operations.size(), Duration.ofNanos(waited));
        }
    }

    /** Drops every queued operation. Waiting callers fail with the reason. */
    public void clear(Throwable reason) {
        ArrayDeque<CompletableFuture<Void>> waiters;
        synchronized (lock) {
            operations.clear();
            waiters = takeWaitersLocked();
        }
        fail(waiters, reason);
    }

    /** Drops every queued operation. */
    public void clear() {
        clear(new IllegalStateException("viewer outbound queue was cleared"));
    }

    private void scheduleDrain() {
        synchronized (lock) {
            if (drainScheduled) {
                return;
            }
            drainScheduled = true;
        }
        try {
            channel.eventLoop().execute(this::drain);
        } catch (Throwable failure) {
            synchronized (lock) {
                drainScheduled = false;
            }
            clear(failure);
            failures.accept(failure);
        }
    }

    private void drain() {
        int processed = 0;
        while (processed < MAX_OPERATIONS_PER_TURN && writable.getAsBoolean()) {
            Operation operation;
            synchronized (lock) {
                if (terminal.getAsBoolean()) {
                    break;
                }
                operation = operations.pollFirst();
            }
            if (operation == null) {
                break;
            }
            try {
                operation.action().run();
            } catch (Throwable failure) {
                stopAfter(failure);
                return;
            }
            processed++;
        }
        try {
            if (processed > 0) {
                flush.run();
            }
        } catch (Throwable failure) {
            stopAfter(failure);
            return;
        }

        ArrayDeque<CompletableFuture<Void>> idle = null;
        ArrayDeque<CompletableFuture<Void>> ended = null;
        synchronized (lock) {
            if (terminal.getAsBoolean()) {
                operations.clear();
                drainScheduled = false;
                ended = takeWaitersLocked();
            } else if (!writable.getAsBoolean()) {
                // The connection's next writability change continues.
                drainScheduled = false;
            } else if (operations.isEmpty()) {
                drainScheduled = false;
                idle = takeWaitersLocked();
            }
        }
        if (ended != null) {
            fail(ended, new IllegalStateException("playback is no longer active"));
            return;
        }
        if (idle != null) {
            idle.forEach(waiter -> waiter.complete(null));
            return;
        }
        if (drainScheduled()) {
            try {
                channel.eventLoop().execute(this::drain);
            } catch (Throwable failure) {
                stopAfter(failure);
            }
        }
    }

    private boolean drainScheduled() {
        synchronized (lock) {
            return drainScheduled;
        }
    }

    private void stopAfter(Throwable failure) {
        synchronized (lock) {
            drainScheduled = false;
        }
        clear(failure);
        failures.accept(failure);
    }

    private ArrayDeque<CompletableFuture<Void>> takeWaitersLocked() {
        ArrayDeque<CompletableFuture<Void>> waiters = new ArrayDeque<>(idleWaiters);
        idleWaiters.clear();
        return waiters;
    }

    private static void fail(ArrayDeque<CompletableFuture<Void>> waiters, Throwable reason) {
        for (CompletableFuture<Void> waiter : waiters) {
            waiter.completeExceptionally(reason);
        }
    }

    /** One queued operation and when it was added. */
    private record Operation(Runnable action, long enqueuedAt) {
    }
}
