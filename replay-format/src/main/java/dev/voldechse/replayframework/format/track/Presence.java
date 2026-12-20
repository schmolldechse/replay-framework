package dev.voldechse.replayframework.format.track;

import java.util.Objects;
import java.util.OptionalLong;

/**
 * A stretch of time in which a subject was part of the recording.
 *
 * @param fromNanos replay time at which it became part of the recording
 * @param untilNanos replay time at which it left, exclusive; empty when it
 *                   stayed to the end of the recording
 */
public record Presence(long fromNanos, OptionalLong untilNanos) {

    /** Validates the interval bounds. */
    public Presence {
        Objects.requireNonNull(untilNanos, "untilNanos");
        if (fromNanos < 0L || (untilNanos.isPresent() && untilNanos.getAsLong() < fromNanos)) {
            throw new IllegalArgumentException("presence must start at zero or later and not end before it starts");
        }
    }

    /** Whether the subject was part of the recording at a replay time. */
    public boolean contains(long nanos) {
        return nanos >= fromNanos && (untilNanos.isEmpty() || nanos < untilNanos.getAsLong());
    }
}
