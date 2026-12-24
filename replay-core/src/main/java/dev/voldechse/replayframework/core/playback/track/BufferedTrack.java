package dev.voldechse.replayframework.core.playback.track;

import dev.voldechse.replayframework.api.playback.PlaybackBufferOptions;
import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.core.async.Owner;
import dev.voldechse.replayframework.core.async.Parallel;
import dev.voldechse.replayframework.core.playback.buffer.BufferWindow;
import dev.voldechse.replayframework.core.playback.buffer.PlaybackBuffer;
import dev.voldechse.replayframework.core.playback.timeline.PlaybackData;
import dev.voldechse.replayframework.core.reading.cache.SegmentCache.SegmentRef;
import dev.voldechse.replayframework.core.reading.track.SegmentFrames;
import dev.voldechse.replayframework.core.reading.track.SegmentSource.LoadedSegment;
import dev.voldechse.replayframework.core.reading.track.TrackReader;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Queue;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentLinkedQueue;

/** A played track whose segments around the position are held in memory. */
public final class BufferedTrack implements PlayedTracks.Track {

    private final TrackReader reader;
    private final PlaybackBuffer buffer;
    private final int parallelReads;

    /**
     * @param reader reads the track
     * @param durationNanos the duration of the replay
     * @param options the buffer options of the session
     * @param shared what the buffers of the session share
     * @param owner the thread of the playback
     */
    public BufferedTrack(
            TrackReader reader,
            long durationNanos,
            PlaybackBufferOptions options,
            PlaybackBuffer.Shared shared,
            Owner owner) {
        this.reader = Objects.requireNonNull(reader, "reader");
        this.parallelReads = options.maxParallelFetches();
        this.buffer = new PlaybackBuffer(
                reader.track().id().value(), reader.segments(), reader, durationNanos, options, shared, owner);
    }

    @Override
    public void move(long positionNanos, PlaybackSpeed speed) {
        buffer.move(positionNanos, speed);
    }

    @Override
    public boolean holds(long startNanos, long endNanos) {
        return buffer.holds(startNanos, endNanos);
    }

    @Override
    public List<RawPacketFrame> framesBetween(long startNanos, long endNanos) {
        return buffer.framesBetween(startNanos, endNanos);
    }

    @Override
    public BufferWindow window(long positionNanos) {
        return buffer.window(positionNanos);
    }

    @Override
    public Callable<PlayedTracks.Restored> restore(BarrierTimeline.Barrier barrier, long endNanos) {
        Loan loan = new Loan(buffer.held());
        return () -> new PlayedTracks.Restored(
                reader.checkpoint(barrier), reader.framesAfter(barrier, endNanos, loan), loan::keep);
    }

    @Override
    public Callable<PlaybackData.Excerpt> read(long startNanos, long endNanos) {
        Loan loan = new Loan(buffer.held());
        return () -> new PlaybackData.Excerpt(
                List.of(), reader.framesBetween(startNanos, endNanos, loan), loan::keep);
    }

    @Override
    public void close() {
        buffer.close();
    }

    /** The segments in memory when reading was prepared, and those read since. */
    private final class Loan implements TrackReader.Segments {
        private final Map<Integer, SegmentFrames> held;
        private final Queue<LoadedSegment> loaded = new ConcurrentLinkedQueue<>();

        private Loan(Map<Integer, SegmentFrames> held) {
            this.held = held;
        }

        @Override
        public List<SegmentFrames> read(List<SegmentRef> required) throws IOException {
            return Parallel.map(required, parallelReads, segment -> {
                SegmentFrames known = held.get(segment.ordinal());
                if (known != null) {
                    return known;
                }
                LoadedSegment read = reader.read(segment);
                loaded.add(read);
                return read.frames();
            });
        }

        private void keep() {
            loaded.forEach(buffer::add);
        }
    }
}
