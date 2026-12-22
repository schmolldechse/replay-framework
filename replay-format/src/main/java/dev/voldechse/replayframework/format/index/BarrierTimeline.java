package dev.voldechse.replayframework.format.index;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * The checkpoint barriers of one replay, shared by all of its tracks.
 *
 * <p>A barrier is identified by its ordinal and has a single replay time for
 * the whole recording. Track indexes refer to barriers by ordinal and keep
 * only their own segment position there, so seeking, presence and state
 * queries all use this one timeline instead of the index of a reference
 * track.</p>
 */
public final class BarrierTimeline {

    private final List<Barrier> barriers;

    /**
     * One checkpoint barrier.
     *
     * @param ordinal zero-based barrier ordinal
     * @param elapsedNanos replay time of the barrier in nanoseconds
     */
    public record Barrier(int ordinal, long elapsedNanos) {
        /** Validates the barrier coordinates. */
        public Barrier {
            if (ordinal < 0) {
                throw new IllegalArgumentException("ordinal must not be negative");
            }
            if (elapsedNanos < 0L) {
                throw new IllegalArgumentException("elapsedNanos must not be negative");
            }
        }
    }

    private BarrierTimeline(List<Barrier> barriers) {
        this.barriers = barriers;
    }

    /**
     * Creates a timeline from barrier times in ordinal order.
     *
     * @param elapsedNanos replay times of the barriers
     * @return immutable timeline
     */
    public static BarrierTimeline ofTimes(List<Long> elapsedNanos) {
        List<Barrier> barriers = new ArrayList<>(elapsedNanos.size());
        long previous = 0L;
        for (long elapsed : elapsedNanos) {
            if (elapsed < previous) {
                throw new IllegalArgumentException("barrier times must be ordered");
            }
            barriers.add(new Barrier(barriers.size(), elapsed));
            previous = elapsed;
        }
        return new BarrierTimeline(List.copyOf(barriers));
    }

    /** Whether this timeline has no barriers. */
    public boolean isEmpty() {
        return barriers.isEmpty();
    }

    /** The number of barriers. */
    public int size() {
        return barriers.size();
    }

    /** The barriers in ordinal order. */
    public List<Barrier> barriers() {
        return barriers;
    }

    /** The replay time of one barrier. */
    public long elapsedNanos(int ordinal) {
        return barriers.get(ordinal).elapsedNanos();
    }

    /**
     * Finds the last barrier at or before the target.
     *
     * @param target nonnegative replay target
     * @return the barrier, or empty before the first barrier
     */
    public Optional<Barrier> seekFloor(Duration target) {
        Objects.requireNonNull(target, "target");
        if (target.isNegative()) {
            throw new IllegalArgumentException("target must not be negative");
        }
        final long targetNanos;
        try {
            targetNanos = target.toNanos();
        } catch (ArithmeticException exception) {
            throw new IllegalArgumentException("target duration exceeds nanosecond range", exception);
        }
        int low = 0;
        int high = barriers.size() - 1;
        int result = -1;
        while (low <= high) {
            int middle = (low + high) >>> 1;
            if (barriers.get(middle).elapsedNanos() <= targetNanos) {
                result = middle;
                low = middle + 1;
            } else {
                high = middle - 1;
            }
        }
        return result < 0 ? Optional.empty() : Optional.of(barriers.get(result));
    }

    @Override
    public boolean equals(Object other) {
        return this == other || (other instanceof BarrierTimeline timeline
                && barriers.equals(timeline.barriers));
    }

    @Override
    public int hashCode() {
        return barriers.hashCode();
    }

    @Override
    public String toString() {
        return "BarrierTimeline" + barriers;
    }
}
