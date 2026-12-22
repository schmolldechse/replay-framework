package dev.voldechse.replayframework.core.playback.timeline;

import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import java.util.Objects;

/**
 * Where a playback is and how it moves on: a position at a time, from which
 * every later position follows. A change makes a new clock.
 *
 * @param durationNanos the duration of the replay, which no position exceeds
 * @param positionNanos the position at the last change
 * @param changedNanos the time of the last change
 * @param speed how fast it runs
 * @param running whether it runs
 */
record PlaybackClock(
        long durationNanos, long positionNanos, long changedNanos, PlaybackSpeed speed, boolean running) {

    PlaybackClock {
        if (durationNanos < 0L) {
            throw new IllegalArgumentException("durationNanos must not be negative");
        }
        Objects.requireNonNull(speed, "speed");
        positionNanos = Math.clamp(positionNanos, 0L, durationNanos);
    }

    /** A clock that stands at the beginning. */
    static PlaybackClock atStart(long durationNanos) {
        return new PlaybackClock(durationNanos, 0L, 0L, PlaybackSpeed.NORMAL, false);
    }

    /** The position at a time. */
    long positionAt(long nowNanos) {
        if (!running) {
            return positionNanos;
        }
        long scaled = scale(Math.max(0L, nowNanos - changedNanos), speed);
        return scaled >= durationNanos - positionNanos ? durationNanos : positionNanos + scaled;
    }

    PlaybackClock started(long nowNanos) {
        return new PlaybackClock(durationNanos, positionAt(nowNanos), nowNanos, speed, true);
    }

    PlaybackClock stopped(long nowNanos) {
        return new PlaybackClock(durationNanos, positionAt(nowNanos), nowNanos, speed, false);
    }

    PlaybackClock at(PlaybackSpeed next, long nowNanos) {
        return new PlaybackClock(durationNanos, positionAt(nowNanos), nowNanos, next, running);
    }

    /** A clock that stands at another position. */
    PlaybackClock movedTo(long targetNanos, long nowNanos) {
        return new PlaybackClock(durationNanos, targetNanos, nowNanos, speed, false);
    }

    private static long scale(long elapsedNanos, PlaybackSpeed speed) {
        return switch (speed) {
            case QUARTER -> elapsedNanos / 4L;
            case HALF -> elapsedNanos / 2L;
            case NORMAL -> elapsedNanos;
            case DOUBLE -> elapsedNanos > Long.MAX_VALUE / 2L ? Long.MAX_VALUE : elapsedNanos * 2L;
            case QUADRUPLE -> elapsedNanos > Long.MAX_VALUE / 4L ? Long.MAX_VALUE : elapsedNanos * 4L;
        };
    }
}
