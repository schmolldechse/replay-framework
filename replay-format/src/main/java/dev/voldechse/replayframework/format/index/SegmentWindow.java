package dev.voldechse.replayframework.format.index;

/**
 * The time a segment covers, so playback knows which segments to load for a
 * position without opening them. Its segment ordinal is its position in the
 * index.
 *
 * @param startNanos replay time of the segment's first frame
 * @param endNanos replay time of the segment's last frame
 * @param frameCount number of frames in the segment
 */
public record SegmentWindow(long startNanos, long endNanos, long frameCount) {

    /** Validates the window. */
    public SegmentWindow {
        if (startNanos < 0L) {
            throw new IllegalArgumentException("startNanos must not be negative");
        }
        if (endNanos < startNanos) {
            throw new IllegalArgumentException("endNanos must not precede startNanos");
        }
        if (frameCount < 1L) {
            throw new IllegalArgumentException("a segment has at least one frame");
        }
    }
}
