package dev.voldechse.replayframework.core.recording.writer;

import dev.voldechse.replayframework.adapter.capture.CaptureEvent;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongSupplier;

/**
 * Bounded multi-producer/single-consumer queue for one recording session.
 *
 * <p>The byte counter is the admission control. A producer reserves its
 * packet's payload size and a fixed overhead before publishing an entry, so an overflow
 * cannot look like a successfully accepted packet. The queue never waits for
 * space; the session converts {@link QueueOverflowException} into its
 * terminal {@code QUEUE_OVERFLOW} failure.</p>
 *
 * <p>The recording ends at the moment its queue closes. Whatever ends it closes
 * the queue, and nothing the queue accepted was captured later than that.</p>
 */
public final class SessionPacketQueue {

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

    private record Entry(CaptureEvent packet, long bytes) {
    }

    private final long maxBytes;
    private final ConcurrentLinkedQueue<Entry> entries = new ConcurrentLinkedQueue<>();
    private final AtomicLong queuedBytes = new AtomicLong();
    private final AtomicLong peakBytes = new AtomicLong();
    private final AtomicInteger producersInFlight = new AtomicInteger();
    private final AtomicReference<State> state = new AtomicReference<>(State.OPEN);
    private final Semaphore signal = new Semaphore(0);
    private final LongSupplier nanoTime;
    /** Guarded by this queue, as is leaving {@link State#OPEN}: whoever finds it empty is before the end. */
    private OptionalLong end = OptionalLong.empty();

    public SessionPacketQueue(long maxBytes) {
        this(maxBytes, System::nanoTime);
    }

    /** @param nanoTime the clock the capture points are taken from */
    SessionPacketQueue(long maxBytes, LongSupplier nanoTime) {
        if (maxBytes <= 0L) {
            throw new IllegalArgumentException("maxBytes must be positive");
        }
        this.maxBytes = maxBytes;
        this.nanoTime = Objects.requireNonNull(nanoTime, "nanoTime");
    }

    /**
     * Reserves bytes and publishes one packet without waiting for a consumer.
     * A producer that already passed the OPEN check is allowed to publish while
     * close is racing; otherwise close could strand a reserved packet.
     */
    public void enqueue(CaptureEvent packet) {
        Objects.requireNonNull(packet, "packet");
        producersInFlight.incrementAndGet();
        try {
            if (state.get() != State.OPEN) {
                throw new IllegalStateException("session packet queue is closed for enqueue");
            }

            long bytes = ENTRY_OVERHEAD_BYTES + packet.payloadBytes();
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
    public long maxBytes() {
        return maxBytes;
    }

    /** Returns the most bytes that were reserved at once. */
    public long peakBytes() {
        return peakBytes.get();
    }

    /** Returns the currently reserved bytes. */
    public long queuedBytes() {
        return queuedBytes.get();
    }

    /**
     * Removes the next packet, waiting only on the writer-side signal.
     * {@link Optional#empty()} is returned only after closing, all in-flight
     * producers and all previously published entries have been observed.
     */
    Optional<CaptureEvent> awaitNext() throws InterruptedException {
        for (;;) {
            // Asked before the entries: a producer still in flight may publish the last one.
            boolean lastPublished = state.get() != State.OPEN && producersInFlight.get() == 0;
            Optional<CaptureEvent> next = pollNext();
            if (next.isPresent()) {
                return next;
            }

            if (lastPublished) {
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
    Optional<CaptureEvent> pollNext() {
        Entry entry = entries.poll();
        if (entry == null) {
            return Optional.empty();
        }
        queuedBytes.addAndGet(-entry.bytes());
        return Optional.of(entry.packet());
    }

    /**
     * Returns when the recording ended, as a capture time: the moment the
     * queue closed, whether or not it has drained. Empty while it is open.
     */
    public synchronized OptionalLong end() {
        return end;
    }

    /** Returns true only after closing has been observed and the queue drained. */
    public boolean closed() {
        return state.get() == State.CLOSED;
    }

    /** Prevents new reservations while preserving all already published entries. */
    public synchronized void closeForEnqueue() {
        if (state.compareAndSet(State.OPEN, State.CLOSING)) {
            // Read after the last packet was let in, so none is later than the end.
            end = OptionalLong.of(nanoTime.getAsLong());
        }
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
    public static final class QueueOverflowException extends RuntimeException {
        QueueOverflowException(long maxBytes, long requestedBytes) {
            super("capture queue byte budget exceeded: max=" + maxBytes
                    + ", requested=" + requestedBytes);
        }
    }
}
