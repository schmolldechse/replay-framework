package dev.voldechse.replayframework.core.playback.track;

import dev.voldechse.replayframework.core.playback.buffer.SegmentFrames;
import dev.voldechse.replayframework.core.playback.buffer.SegmentSource;
import dev.voldechse.replayframework.core.playback.cache.SegmentCache.SegmentRef;
import dev.voldechse.replayframework.format.CorruptReplayArtifactException;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpoint;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import dev.voldechse.replayframework.format.index.ReplayIndex;
import dev.voldechse.replayframework.format.index.SeekPoint;
import dev.voldechse.replayframework.format.track.TrackSpec;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Reads one track of a replay: what restores it at a barrier and the frames
 * after it. Reading blocks and may happen on several threads at once. It
 * keeps only the last checkpoints it read, because the next one is usually
 * the same or stored as a change to one of them.
 */
public abstract class TrackReader implements SegmentSource {

    /** The last checkpoint and the one it is based on. */
    private static final int KEPT_CHECKPOINTS = 2;

    private final TrackSpec track;
    private final BarrierTimeline barriers;
    private final ReplayIndex index;
    private final List<SegmentRef> segments;
    private final Map<Integer, ReplayCheckpoint> checkpoints = new LinkedHashMap<>(4, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Integer, ReplayCheckpoint> eldest) {
            return size() > KEPT_CHECKPOINTS;
        }
    };

    /**
     * @param track the track
     * @param barriers the barriers of the replay
     * @param index the track's index
     * @param segments its segments in order of time
     */
    protected TrackReader(TrackSpec track, BarrierTimeline barriers, ReplayIndex index, List<SegmentRef> segments) {
        this.track = Objects.requireNonNull(track, "track");
        this.barriers = Objects.requireNonNull(barriers, "barriers");
        this.index = Objects.requireNonNull(index, "index");
        this.segments = List.copyOf(segments);
    }

    /** Reads a checkpoint as it is stored; an empty one when the track has none at the barrier. */
    protected abstract ReplayCheckpoint stored(int ordinal) throws IOException;

    public final TrackSpec track() {
        return track;
    }

    final List<SegmentRef> segments() {
        return segments;
    }

    /** What restores the track at a barrier; empty when the track had nothing there. */
    final ReplayCheckpoint checkpoint(BarrierTimeline.Barrier barrier) throws IOException {
        int ordinal = barrier.ordinal();
        synchronized (checkpoints) {
            ReplayCheckpoint known = checkpoints.get(ordinal);
            if (known != null) {
                return known;
            }
        }
        ReplayCheckpoint checkpoint = stored(ordinal);
        if (checkpoint.base().isPresent()) {
            ReplayCheckpoint base = checkpoint(barriers.barriers().get(checkpoint.base().getAsInt()));
            try {
                checkpoint = checkpoint.on(base);
            } catch (IllegalArgumentException mismatch) {
                throw new CorruptReplayArtifactException(mismatch.getMessage(), mismatch);
            }
        }
        synchronized (checkpoints) {
            checkpoints.put(ordinal, checkpoint);
        }
        return checkpoint;
    }

    /**
     * The frames that follow a barrier, before a time.
     *
     * @param from where the segments come from
     */
    final List<RawPacketFrame> framesAfter(BarrierTimeline.Barrier barrier, long endNanos, Segments from)
            throws IOException {
        SeekPoint point = index.points().get(barrier.ordinal());
        List<SegmentRef> required = segments.stream()
                .filter(segment -> segment.ordinal() >= point.segmentOrdinal() && segment.startNanos() < endNanos)
                .toList();
        List<RawPacketFrame> frames = new ArrayList<>();
        List<SegmentFrames> read = from.read(required);
        for (int position = 0; position < read.size(); position++) {
            boolean cut = required.get(position).ordinal() == point.segmentOrdinal();
            frames.addAll(read.get(position).after(cut ? point.frameOffset() : 0L, endNanos));
        }
        return frames;
    }

    /** The frames from a time on and before another. */
    final List<RawPacketFrame> framesBetween(long startNanos, long endNanos, Segments from) throws IOException {
        List<RawPacketFrame> frames = new ArrayList<>();
        for (SegmentFrames segment : from.read(segments.stream()
                .filter(segment -> segment.endNanos() >= startNanos && segment.startNanos() < endNanos)
                .toList())) {
            frames.addAll(segment.between(startNanos, endNanos));
        }
        return frames;
    }

    /** Hands out segments, read or remembered. */
    @FunctionalInterface
    interface Segments {
        /** The frames of the segments, in the same order. */
        List<SegmentFrames> read(List<SegmentRef> required) throws IOException;
    }
}
