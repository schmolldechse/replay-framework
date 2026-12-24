package dev.voldechse.replayframework.core.playback.buffer;

/**
 * The stretch of a replay around a position of which everything is in memory.
 *
 * @param startNanos where it begins
 * @param endNanos where it ends
 */
public record BufferWindow(long startNanos, long endNanos) {

    /** Validates the order of both ends. */
    public BufferWindow {
        if (startNanos < 0L || endNanos < startNanos) {
            throw new IllegalArgumentException("a window ends after it begins");
        }
    }

    /** Whether a position lies in the window. */
    public boolean contains(long positionNanos) {
        return startNanos <= positionNanos && positionNanos <= endNanos;
    }

    /** How much is in memory before a position, or zero outside the window. */
    public long behind(long positionNanos) {
        return contains(positionNanos) ? positionNanos - startNanos : 0L;
    }

    /** How much is in memory after a position, or zero outside the window. */
    public long ahead(long positionNanos) {
        return contains(positionNanos) ? endNanos - positionNanos : 0L;
    }

    /** What both windows cover. They must have a position in common. */
    public BufferWindow and(BufferWindow other) {
        return new BufferWindow(Math.max(startNanos, other.startNanos), Math.min(endNanos, other.endNanos));
    }
}
