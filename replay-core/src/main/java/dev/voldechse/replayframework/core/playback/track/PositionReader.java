package dev.voldechse.replayframework.core.playback.track;

import dev.voldechse.replayframework.core.playback.buffer.SegmentFrames;
import dev.voldechse.replayframework.core.playback.cache.SegmentCache.SegmentRef;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Reads a track at any position when somebody asks, not while it plays. It
 * keeps the segments the last question needed, because the next one is
 * usually about a moment close by. Reading blocks; questions are answered
 * one after the other.
 */
public final class PositionReader {

    private final TrackReader track;
    private final BarrierTimeline barriers;
    private final long durationNanos;
    private Map<Integer, SegmentFrames> kept = Map.of();

    public PositionReader(TrackReader track, BarrierTimeline barriers, long durationNanos) {
        this.track = Objects.requireNonNull(track, "track");
        this.barriers = Objects.requireNonNull(barriers, "barriers");
        this.durationNanos = durationNanos;
    }

    /**
     * What the track held at a position: its checkpoint at the barrier before
     * and the frames since, nothing older than a given time.
     */
    public synchronized Content at(long positionNanos, long sinceNanos) throws IOException {
        BarrierTimeline.Barrier barrier = barriers.seekFloor(Duration.ofNanos(positionNanos))
                .orElseThrow(() -> new IllegalStateException("replay has no checkpoint before " + positionNanos));
        List<RawPacketFrame> after = track.framesAfter(
                barrier, Math.min(positionNanos, durationNanos) + 1L, this::remembered);
        if (barrier.elapsedNanos() >= sinceNanos) {
            return new Content(barrier.ordinal(), sinceNanos, track.checkpoint(barrier).frames(), after);
        }
        return new Content(barrier.ordinal(), sinceNanos, List.of(),
                after.stream().filter(frame -> frame.elapsedNanos() >= sinceNanos).toList());
    }

    private List<SegmentFrames> remembered(List<SegmentRef> required) throws IOException {
        Map<Integer, SegmentFrames> read = new LinkedHashMap<>();
        for (SegmentRef segment : required) {
            SegmentFrames known = kept.get(segment.ordinal());
            read.put(segment.ordinal(), known == null ? track.read(segment).frames() : known);
        }
        kept = read;
        return List.copyOf(read.values());
    }

    /**
     * What a track held.
     *
     * @param barrier the ordinal of the barrier it was read from
     * @param sinceNanos the time nothing of it is older than
     * @param checkpoint the state at the barrier
     * @param after the frames since
     */
    public record Content(int barrier, long sinceNanos, List<RawPacketFrame> checkpoint, List<RawPacketFrame> after) {

        /** All frames in the order they apply. */
        public List<RawPacketFrame> frames() {
            List<RawPacketFrame> frames = new ArrayList<>(checkpoint.size() + after.size());
            frames.addAll(checkpoint);
            frames.addAll(after);
            return frames;
        }

        /** Whether another content read from the same track is the same. */
        public boolean sameAs(Content other) {
            return other != null && barrier == other.barrier && sinceNanos == other.sinceNanos
                    && after.size() == other.after.size();
        }
    }
}
