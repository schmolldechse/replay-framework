package dev.voldechse.replayframework.format.index;

import java.util.List;
import java.util.Objects;

/**
 * The index of one track: where playback resumes after each checkpoint
 * barrier, and the time each segment covers. It grows with the barriers and
 * segments of a recording, not with its packets. The barriers themselves are
 * in the manifest.
 */
public final class ReplayIndex {

    private final List<SeekPoint> points;
    private final List<SegmentWindow> segments;

    private ReplayIndex(List<SeekPoint> points, List<SegmentWindow> segments) {
        Objects.requireNonNull(points, "points");
        Objects.requireNonNull(segments, "segments");
        if (points.isEmpty()) {
            throw new IllegalArgumentException("an index has at least the initial seek point");
        }
        for (SeekPoint point : points) {
            Objects.requireNonNull(point, "points contains null");
        }
        for (SegmentWindow window : segments) {
            Objects.requireNonNull(window, "segments contains null");
        }
        for (int position = 0; position < points.size(); position++) {
            SeekPoint point = points.get(position);
            if (segments.isEmpty()) {
                if (point.segmentOrdinal() != 0 || point.frameOffset() != 0L) {
                    throw new IllegalArgumentException("a track without segments has no frame position");
                }
            } else if (point.segmentOrdinal() >= segments.size()) {
                throw new IllegalArgumentException("seek point names a segment that does not exist");
            }
            if (position > 0) {
                SeekPoint previous = points.get(position - 1);
                if (point.segmentOrdinal() < previous.segmentOrdinal()
                        || (point.segmentOrdinal() == previous.segmentOrdinal()
                                && point.frameOffset() < previous.frameOffset())) {
                    throw new IllegalArgumentException("seek points must be ordered by frame position");
                }
            }
        }
        for (int position = 1; position < segments.size(); position++) {
            if (segments.get(position).startNanos() < segments.get(position - 1).endNanos()) {
                throw new IllegalArgumentException("segment time windows must be ordered");
            }
        }
        this.points = List.copyOf(points);
        this.segments = List.copyOf(segments);
    }

    /**
     * Creates an immutable index.
     *
     * @param points one seek point per checkpoint barrier, in barrier order, at least one
     * @param segments the time window of each segment, in segment order
     * @return immutable replay index
     */
    public static ReplayIndex of(List<SeekPoint> points, List<SegmentWindow> segments) {
        return new ReplayIndex(points, segments);
    }

    /** The seek points, one per checkpoint barrier. The point at position <i>n</i> is barrier <i>n</i>. */
    public List<SeekPoint> points() {
        return points;
    }

    /** The time window of each segment. The window at position <i>n</i> is segment <i>n</i>. */
    public List<SegmentWindow> segments() {
        return segments;
    }
}
