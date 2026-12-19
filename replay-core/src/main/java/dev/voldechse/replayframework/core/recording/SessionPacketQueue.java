package dev.voldechse.replayframework.core.recording;

import dev.voldechse.replayframework.adapter.CaptureBridge;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Bounded multi-producer/single-consumer queue for one recording session.
 *
 * <p>The byte counter is the admission control. A producer reserves its
 * packet's payload size and a fixed overhead before publishing an entry, so an overflow
 * cannot look like a successfully accepted packet. The queue never waits for
 * space; the session converts {@link QueueOverflowException} into its
 * terminal {@code QUEUE_OVERFLOW} failure.</p>
 */
final class SessionPacketQueue {

    private enum State {
        /** New entries may reserve bytes and publish. */
        OPEN,
        /** New reservations are blocked; already reserved producers may publish. */
        CLOSING,
        /** Closing was observed after all entries and producers drained. */
        CLOSED
    }

    /** Estimated heap of a queued packet besides its payload: entry, node, packet and context. */
    static final long ENTRY_OVERHEAD_BYTES = 128L;

    private record Entry(CaptureBridge.CapturePacket packet, long bytes) {
    }

    private final long maxBytes;
    private final ConcurrentLinkedQueue<Entry> entries = new ConcurrentLinkedQueue<>();
    private final AtomicLong queuedBytes = new AtomicLong();
    private final AtomicLong peakBytes = new AtomicLong();
    private final AtomicInteger producersInFlight = new AtomicInteger();
    private final AtomicReference<State> state = new AtomicReference<>(State.OPEN);
    private final Semaphore signal = new Semaphore(0);

    SessionPacketQueue(long maxBytes) {
        if (maxBytes <= 0L) {
            throw new IllegalArgumentException("maxBytes must be positive");
        }
        this.maxBytes = maxBytes;
    }

    /**
     * Reserves bytes and publishes one packet without waiting for a consumer.
     * A producer that already passed the OPEN check is allowed to publish while
     * close is racing; otherwise close could strand a reserved packet.
     */
    void enqueue(CaptureBridge.CapturePacket packet) {
        Objects.requireNonNull(packet, "packet");
        producersInFlight.incrementAndGet();
        try {
            if (state.get() != State.OPEN) {
                throw new IllegalStateException("session packet queue is closed for enqueue");
            }

            long bytes = ENTRY_OVERHEAD_BYTES + packet.payload().length();
            reserve(bytes);
            entries.add(new Entry(packet, bytes));
        } finally {
            producersInFlight.decrementAndGet();
            // Wakes the writer for the entry, and a waiter that observed
            // CLOSING while this producer was still publishing.
            signal.release();
        }
    }

    /** Returns the byte limit of the queue. */
    long maxBytes() {
        return maxBytes;
    }

    /** Returns the most bytes that were reserved at once. */
    long peakBytes() {
        return peakBytes.get();
    }

    /** Returns the currently reserved bytes. */
    long queuedBytes() {
        return queuedBytes.get();
    }

    /**
     * Removes the next packet, waiting only on the writer-side signal.
     * {@link Optional#empty()} is returned only after closing, all in-flight
     * producers and all previously published entries have been observed.
     */
    Optional<CaptureBridge.CapturePacket> awaitNext() throws InterruptedException {
        for (;;) {
            Optional<CaptureBridge.CapturePacket> next = pollNext();
            if (next.isPresent()) {
                return next;
            }

            if (state.get() != State.OPEN && producersInFlight.get() == 0) {
                state.set(State.CLOSED);
                return Optional.empty();
            }
            signal.acquire();
        }
    }

    /**
     * Removes the next already-published packet without waiting.
     *
     * <p>This is used by the single writer to advance exactly to an adapter
     * checkpoint barrier after an asynchronous snapshot completes.</p>
     */
    Optional<CaptureBridge.CapturePacket> pollNext() {
        Entry entry = entries.poll();
        if (entry == null) {
            return Optional.empty();
        }
        queuedBytes.addAndGet(-entry.bytes());
        return Optional.of(entry.packet());
    }

    /** Returns true once no new packet is admitted, whether or not the queue has drained. */
    boolean closing() {
        return state.get() != State.OPEN;
    }

    /** Returns true only after closing has been observed and the queue drained. */
    boolean closed() {
        return state.get() == State.CLOSED;
    }

    /** Prevents new reservations while preserving all already published entries. */
    void closeForEnqueue() {
        state.compareAndSet(State.OPEN, State.CLOSING);
        signal.release();
    }

    /** Idempotently closes admission and wakes a waiting writer. */
    void close() {
        closeForEnqueue();
    }

    private void reserve(long bytes) {
        for (;;) {
            long current = queuedBytes.get();
            final long next;
            try {
                next = Math.addExact(current, bytes);
            } catch (ArithmeticException overflow) {
                throw new QueueOverflowException(maxBytes, bytes);
            }
            if (next > maxBytes) {
                throw new QueueOverflowException(maxBytes, bytes);
            }
            if (queuedBytes.compareAndSet(current, next)) {
                peakBytes.accumulateAndGet(next, Math::max);
                return;
            }
        }
    }

    /** Signals that a packet could not be admitted without silently dropping it. */
    static final class QueueOverflowException extends RuntimeException {
        QueueOverflowException(long maxBytes, long requestedBytes) {
            super("capture queue byte budget exceeded: max=" + maxBytes
                    + ", requested=" + requestedBytes);
        }
    }
}
