package dev.voldechse.replayframework.core.playback;

import dev.voldechse.replayframework.api.playback.PlaybackSpeed;

import java.util.Objects;
import java.util.function.LongSupplier;

/**
 * Session-local monotone playback clock.
 *
 * <p>The clock is one immutable {@link State} behind a volatile reference.
 * Changes are made by one thread at a time (the timeline holds its lock);
 * any thread reads a state that was published whole, so a reader never sees
 * a new position with an old time base.</p>
 */
final class PlaybackClock {

    /** One state of the clock; every change replaces it. */
    record State(
            long durationNanos,
            long positionAtLastChangeNanos,
            long timeAtLastChangeNanos,
            PlaybackSpeed speed,
            boolean playing) {

        /** The position at a time. */
        long positionNanos(long nowNanos) {
            if (!playing) {
                return positionAtLastChangeNanos;
            }
            long elapsedNanos = nowNanos <= timeAtLastChangeNanos ? 0L : nowNanos - timeAtLastChangeNanos;
            long scaledNanos = scale(elapsedNanos, speed);
            return clamp(saturatingAdd(positionAtLastChangeNanos, scaledNanos), durationNanos);
        }

        private State playedAt(long nowNanos) {
            long position = positionNanos(nowNanos);
            return new State(durationNanos, position, nowNanos, speed, position < durationNanos);
        }

        private State pausedAt(long nowNanos) {
            return new State(durationNanos, positionNanos(nowNanos), nowNanos, speed, false);
        }

        private State withSpeed(PlaybackSpeed next, long nowNanos) {
            return new State(durationNanos, positionNanos(nowNanos), nowNanos, next, playing);
        }

        private State seekedTo(long targetNanos, long nowNanos) {
            long position = clamp(targetNanos, durationNanos);
            return new State(durationNanos, position, nowNanos, speed, playing && position < durationNanos);
        }
    }

    private final LongSupplier nowNanos;
    private volatile State state;

    PlaybackClock(long durationNanos, PlaybackSpeed speed) {
        this(durationNanos, speed, System::nanoTime);
    }

    PlaybackClock(long durationNanos, PlaybackSpeed speed, LongSupplier nowNanos) {
        if (durationNanos < 0L) {
            throw new IllegalArgumentException("durationNanos must not be negative");
        }
        Objects.requireNonNull(speed, "speed");
        this.nowNanos = Objects.requireNonNull(nowNanos, "nowNanos");
        this.state = new State(durationNanos, 0L, nowNanos.getAsLong(), speed, false);
    }

    /** The state now; a pass that decides several things reads it once. */
    State state() {
        return state;
    }

    long positionNanos() {
        return state.positionNanos(nowNanos.getAsLong());
    }

    long nowNanos() {
        return nowNanos.getAsLong();
    }

    long positionNanos(long nowNanos) {
        return state.positionNanos(nowNanos);
    }

    void play(long nowNanos) {
        state = state.playedAt(nowNanos);
    }

    void pause(long nowNanos) {
        state = state.pausedAt(nowNanos);
    }

    void setSpeed(PlaybackSpeed speed, long nowNanos) {
        state = state.withSpeed(Objects.requireNonNull(speed, "speed"), nowNanos);
    }

    void seekTo(long targetNanos, long nowNanos) {
        state = state.seekedTo(targetNanos, nowNanos);
    }

    long durationNanos() {
        return state.durationNanos();
    }

    PlaybackSpeed speed() {
        return state.speed();
    }

    boolean playing() {
        return state.playing();
    }

    private static long scale(long elapsedNanos, PlaybackSpeed speed) {
        return switch (speed) {
            case QUARTER -> elapsedNanos / 4L;
            case HALF -> elapsedNanos / 2L;
            case NORMAL -> elapsedNanos;
            case DOUBLE -> saturatingMultiply(elapsedNanos, 2L);
            case QUADRUPLE -> saturatingMultiply(elapsedNanos, 4L);
        };
    }

    private static long clamp(long value, long durationNanos) {
        return Math.max(0L, Math.min(durationNanos, value));
    }

    private static long saturatingAdd(long left, long right) {
        try {
            return Math.addExact(left, right);
        } catch (ArithmeticException exception) {
            return Long.MAX_VALUE;
        }
    }

    private static long saturatingMultiply(long left, long right) {
        try {
            return Math.multiplyExact(left, right);
        } catch (ArithmeticException exception) {
            return Long.MAX_VALUE;
        }
    }
}
