package dev.voldechse.replayframework.format.checkpoint;

import dev.voldechse.replayframework.format.RawPacketFrame;
import java.util.List;

/**
 * A part of a track's state that is written as a whole, such as one chunk of
 * a terrain. A state that has no such parts is one part.
 *
 * @param key what tells the part from the others of its track
 * @param frames the packets that restore the part, in order, empty in a
 *               stored checkpoint when the part is that of its base
 */
public record StatePart(long key, List<RawPacketFrame> frames) {

    /** Keys lie below this and above its negative, so that the difference of two can be written. */
    public static final long KEY_LIMIT = 1L << 61;

    /** Validates the range of the key. */
    public StatePart {
        if (key <= -KEY_LIMIT || key >= KEY_LIMIT) {
            throw new IllegalArgumentException("part key is out of range: " + key);
        }
        frames = List.copyOf(frames);
    }

    /** A state that consists of one part, or of nothing if there are no packets. */
    public static List<StatePart> single(List<RawPacketFrame> frames) {
        return frames.isEmpty() ? List.of() : List.of(new StatePart(0L, frames));
    }

    /** Whether a checkpoint only names the part, because it is that of the base. */
    boolean unchanged() {
        return frames.isEmpty();
    }
}
