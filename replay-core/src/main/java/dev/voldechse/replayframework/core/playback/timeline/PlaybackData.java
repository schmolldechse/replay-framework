package dev.voldechse.replayframework.core.playback.timeline;

import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.core.playback.buffer.BufferWindow;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Callable;

/**
 * What a playback reads of its replay. It belongs to the thread of the
 * playback and never blocks it: what is in memory is handed out at once, and
 * reading that blocks is prepared as work to be done elsewhere.
 */
public interface PlaybackData extends AutoCloseable {

    /** Moves what is kept in memory to a position and loads what follows it. */
    void move(long positionNanos, PlaybackSpeed speed);

    /**
     * Whether every frame from a time on and before another is in memory. What
     * is missing is loaded next.
     *
     * @throws java.util.concurrent.CompletionException when something in between cannot be read
     */
    boolean holds(long startNanos, long endNanos);

    /** The frames in memory from a time on and before another, in capture order. */
    List<RawPacketFrame> framesBetween(long startNanos, long endNanos);

    /** How much around a position is in memory. */
    BufferWindow window(long positionNanos);

    /**
     * Prepares reading what restores the scene at a barrier and the frames
     * after it, before a time.
     *
     * @return work that blocks and runs elsewhere
     */
    Callable<Excerpt> restore(BarrierTimeline.Barrier barrier, long endNanos);

    /**
     * Prepares reading the frames from a time on and before another.
     *
     * @return work that blocks and runs elsewhere
     */
    Callable<Excerpt> read(long startNanos, long endNanos);

    @Override
    void close();

    /**
     * What was read elsewhere.
     *
     * @param checkpoint what restores the scene at the barrier, empty when only frames were asked for
     * @param frames the frames after it, in capture order
     * @param keep takes what had to be loaded into memory, run by the thread of the playback
     */
    record Excerpt(List<RawPacketFrame> checkpoint, List<RawPacketFrame> frames, Runnable keep) {

        /** Takes copies, because what was read crosses threads. */
        public Excerpt {
            checkpoint = List.copyOf(checkpoint);
            frames = List.copyOf(frames);
            Objects.requireNonNull(keep, "keep");
        }
    }
}
