package dev.voldechse.replayframework.core.playback.track;

import dev.voldechse.replayframework.core.playback.buffer.SegmentFrames;
import dev.voldechse.replayframework.core.playback.cache.SegmentCache.SegmentRef;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpoint;
import dev.voldechse.replayframework.format.checkpoint.StatePart;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import dev.voldechse.replayframework.format.index.ReplayIndex;
import dev.voldechse.replayframework.format.index.SeekPoint;
import dev.voldechse.replayframework.format.index.SegmentWindow;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.track.TrackSpec;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.LongStream;

/** A track in memory: one segment with all its frames, and a checkpoint for some barriers. */
public final class TestTrack extends TrackReader {

    public final AtomicInteger checkpointReads = new AtomicInteger();
    public final AtomicInteger segmentReads = new AtomicInteger();
    private final Map<Integer, List<RawPacketFrame>> checkpoints;
    private final SegmentFrames frames;

    private TestTrack(
            TrackSpec track,
            BarrierTimeline barriers,
            Map<Integer, List<RawPacketFrame>> checkpoints,
            List<RawPacketFrame> frames,
            ReplayIndex index,
            List<SegmentRef> segments) {
        super(track, barriers, index, segments);
        this.checkpoints = checkpoints;
        this.frames = SegmentFrames.of(frames, LongStream.range(0, frames.size()).boxed().toList());
    }

    /**
     * @param checkpoints what restores the track, by barrier
     * @param frames its frames in order; those at the time of a barrier follow it
     */
    public static TestTrack of(
            TrackSpec track,
            BarrierTimeline barriers,
            Map<Integer, List<RawPacketFrame>> checkpoints,
            List<RawPacketFrame> frames) {
        List<SeekPoint> points = barriers.barriers().stream().map(barrier -> new SeekPoint(
                0,
                frames.stream().filter(frame -> frame.elapsedNanos() < barrier.elapsedNanos()).count(),
                checkpoints.containsKey(barrier.ordinal()))).toList();
        if (frames.isEmpty()) {
            return new TestTrack(track, barriers, checkpoints, frames, ReplayIndex.of(points, List.of()), List.of());
        }
        long start = frames.getFirst().elapsedNanos();
        long end = frames.getLast().elapsedNanos();
        ReplayManifest.ArtifactFile file = new ReplayManifest.ArtifactFile(
                ReplayManifest.ArtifactType.SEGMENT, track.directory() + "/segments/00000000.segment", 1L, "0".repeat(64));
        return new TestTrack(track, barriers, checkpoints, frames,
                ReplayIndex.of(points, List.of(new SegmentWindow(start, end, frames.size()))),
                List.of(new SegmentRef(0, file, start, end)));
    }

    @Override
    protected ReplayCheckpoint stored(int ordinal) {
        checkpointReads.incrementAndGet();
        List<RawPacketFrame> state = checkpoints.get(ordinal);
        return state == null
                ? ReplayCheckpoint.empty(ordinal)
                : new ReplayCheckpoint(ordinal, StatePart.single(state), List.of());
    }

    @Override
    public LoadedSegment read(SegmentRef segment) {
        segmentReads.incrementAndGet();
        return new LoadedSegment(segment, frames, true, 0L, 0L);
    }
}
