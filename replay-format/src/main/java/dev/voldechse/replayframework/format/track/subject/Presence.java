package dev.voldechse.replayframework.format.track.subject;

import dev.voldechse.replayframework.api.document.Codec;
import dev.voldechse.replayframework.api.document.Field;
import dev.voldechse.replayframework.api.document.codec.Codecs;
import dev.voldechse.replayframework.api.document.codec.ObjectCodec;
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

    private static final Field<Long> FROM = Codecs.LONG.field("fromNanos");
    private static final Field<Long> UNTIL = Codecs.LONG.field("untilNanos");

    /** How an interval is written; one that lasts to the end leaves {@code untilNanos} out. */
    public static final Codec<Presence> CODEC = ObjectCodec.<Presence>builder("Presence")
            .field(FROM, Presence::fromNanos)
            .field(UNTIL, presence -> presence.untilNanos().isPresent()
                    ? presence.untilNanos().getAsLong()
                    : null)
            .build(document -> new Presence(
                    document.require(FROM),
                    UNTIL.readFrom(document).map(OptionalLong::of).orElseGet(OptionalLong::empty)));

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
