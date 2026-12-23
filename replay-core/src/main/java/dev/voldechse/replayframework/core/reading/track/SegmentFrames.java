package dev.voldechse.replayframework.core.reading.track;

import dev.voldechse.replayframework.format.RawPacketFrame;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * The frames of one decoded segment, with their times for binary search and
 * their places in the segment's body, at which a barrier may cut it.
 */
public final class SegmentFrames {

    /**
     * Heap per frame besides its payload: the frame object, the payload
     * array's header, the list slot and the time and offset entries.
     */
    public static final long FRAME_OVERHEAD_BYTES = 96L;

    /** The order frames were captured in. */
    public static final Comparator<RawPacketFrame> CAPTURE_ORDER = Comparator
            .comparingLong(RawPacketFrame::elapsedNanos)
            .thenComparingLong(RawPacketFrame::serverTick)
            .thenComparingInt(RawPacketFrame::sequence);

    private final List<RawPacketFrame> frames;
    private final long[] times;
    private final long[] offsets;
    private final long bytes;

    private SegmentFrames(List<RawPacketFrame> frames, long[] times, long[] offsets, long bytes) {
        this.frames = frames;
        this.times = times;
        this.offsets = offsets;
        this.bytes = bytes;
    }

    /**
     * @param frames the frames in capture order
     * @param frameOffsets the body offset of each frame
     */
    public static SegmentFrames of(List<RawPacketFrame> frames, List<Long> frameOffsets) {
        List<RawPacketFrame> ordered = List.copyOf(frames);
        if (ordered.size() != Objects.requireNonNull(frameOffsets, "frameOffsets").size()) {
            throw new IllegalArgumentException("frameOffsets must contain one entry per frame");
        }
        long[] times = new long[ordered.size()];
        long[] offsets = new long[ordered.size()];
        long bytes = 0L;
        for (int index = 0; index < ordered.size(); index++) {
            RawPacketFrame frame = ordered.get(index);
            if (index > 0 && CAPTURE_ORDER.compare(frame, ordered.get(index - 1)) < 0) {
                throw new IllegalArgumentException("segment frames must be ordered");
            }
            times[index] = frame.elapsedNanos();
            offsets[index] = Objects.requireNonNull(frameOffsets.get(index), "frameOffsets contains null");
            bytes += FRAME_OVERHEAD_BYTES + frame.payload().length();
        }
        return new SegmentFrames(ordered, times, offsets, bytes);
    }

    /** All frames in capture order. */
    public List<RawPacketFrame> all() {
        return frames;
    }

    /** How many frames there are. */
    public int count() {
        return times.length;
    }

    /** The heap the frames take, payloads included. */
    public long bytes() {
        return bytes;
    }

    /** The time of the first frame. */
    public long startNanos() {
        return times.length == 0 ? Long.MAX_VALUE : times[0];
    }

    /** The time of the last frame. */
    public long endNanos() {
        return times.length == 0 ? Long.MIN_VALUE : times[times.length - 1];
    }

    /** The frames from a time on and before another. */
    public List<RawPacketFrame> between(long startNanos, long endNanos) {
        int from = firstAtOrAfter(startNanos);
        int to = firstAtOrAfter(endNanos);
        return from >= to ? List.of() : frames.subList(from, to);
    }

    /** The frames from a place in the body on and before a time. */
    public List<RawPacketFrame> after(long fromOffset, long endNanos) {
        int from = 0;
        while (from < offsets.length && offsets[from] < fromOffset) {
            from++;
        }
        int to = firstAtOrAfter(endNanos);
        return from >= to ? List.of() : frames.subList(from, to);
    }

    /** The index of the first frame at or after the time. */
    private int firstAtOrAfter(long nanos) {
        int low = 0;
        int high = times.length;
        while (low < high) {
            int middle = (low + high) >>> 1;
            if (times[middle] < nanos) {
                low = middle + 1;
            } else {
                high = middle;
            }
        }
        return low;
    }
}
