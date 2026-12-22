package dev.voldechse.replayframework.adapter.playback.viewer;

import dev.voldechse.replayframework.format.RawPacketFrame;
import java.util.Objects;

/**
 * The last frame that was handed to a viewer, in the replay's frame order:
 * time, server tick and sequence.
 *
 * @param elapsedNanos time of the frame, or -1 before any frame
 * @param serverTick server tick of the frame, or -1
 * @param sequence sequence of the frame within its tick, or -1
 */
public record FrameCursor(long elapsedNanos, long serverTick, int sequence) {

    /** Before every frame. */
    public static final FrameCursor START = new FrameCursor(-1L, -1L, -1);

    /** Validates the coordinates. */
    public FrameCursor {
        if (elapsedNanos < -1L || serverTick < -1L || sequence < -1) {
            throw new IllegalArgumentException("cursor coordinates must be at least -1");
        }
    }

    /** The cursor at a frame. */
    public static FrameCursor at(RawPacketFrame frame) {
        Objects.requireNonNull(frame, "frame");
        return new FrameCursor(frame.elapsedNanos(), frame.serverTick(), frame.sequence());
    }

    /**
     * A cursor after every frame at one replay time.
     *
     * <p>A full rebuild without delta frames has already applied the
     * checkpoint body for that time. The segment may still contain frames at
     * the same timestamp before the checkpoint body offset; this cursor keeps
     * them out of the next pass.</p>
     */
    public static FrameCursor afterAllAt(long elapsedNanos) {
        return new FrameCursor(elapsedNanos, Long.MAX_VALUE, Integer.MAX_VALUE);
    }

    /** Whether the frame comes after this cursor. */
    public boolean isBefore(RawPacketFrame frame) {
        Objects.requireNonNull(frame, "frame");
        if (elapsedNanos < 0L || frame.elapsedNanos() != elapsedNanos) {
            return elapsedNanos < 0L || frame.elapsedNanos() > elapsedNanos;
        }
        if (frame.serverTick() != serverTick) {
            return frame.serverTick() > serverTick;
        }
        return frame.sequence() > sequence;
    }
}
