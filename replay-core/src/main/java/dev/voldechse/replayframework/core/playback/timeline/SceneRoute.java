package dev.voldechse.replayframework.core.playback.timeline;

import dev.voldechse.replayframework.adapter.playback.viewer.FrameCursor;
import dev.voldechse.replayframework.adapter.playback.viewer.PlaybackEmissionMode;
import dev.voldechse.replayframework.adapter.playback.viewer.ShownPosition;
import dev.voldechse.replayframework.adapter.playback.viewer.ViewerStream;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

/** How the viewer's scene gets to a position. */
sealed interface SceneRoute {

    /** The position. */
    long targetNanos();

    /** Prepares reading what the route needs; the work blocks and runs elsewhere. */
    Callable<PlaybackData.Excerpt> read(PlaybackData data);

    /** Shows the viewer what was read. */
    void show(PlaybackData.Excerpt read, ViewerStream viewer);

    /**
     * Chooses the route: the scene is moved on when it is intact and the
     * position follows it before the next barrier, and is built anew otherwise.
     *
     * @param targetNanos the position
     * @param barriers the barriers of the replay
     * @param shown how far the viewer was served
     * @param intact whether the viewer's client shows exactly that
     */
    static SceneRoute to(long targetNanos, BarrierTimeline barriers, ShownPosition shown, boolean intact) {
        BarrierTimeline.Barrier barrier = barriers.seekFloor(Duration.ofNanos(targetNanos))
                .orElseThrow(() -> new IllegalStateException("replay has no floor checkpoint"));
        long servedNanos = shown.cursor().elapsedNanos();
        boolean follows = targetNanos > shown.positionNanos()
                && servedNanos >= 0L
                && servedNanos <= shown.positionNanos()
                && barriers.seekFloor(Duration.ofNanos(shown.positionNanos())).filter(barrier::equals).isPresent();
        return intact && follows ? new Advance(targetNanos, shown) : new Rebuild(targetNanos, barrier);
    }

    /**
     * Builds the scene from a checkpoint and the frames after it.
     *
     * @param targetNanos the position
     * @param barrier the barrier of the checkpoint
     */
    record Rebuild(long targetNanos, BarrierTimeline.Barrier barrier) implements SceneRoute {

        @Override
        public Callable<PlaybackData.Excerpt> read(PlaybackData data) {
            return data.restore(barrier, targetNanos + 1L);
        }

        @Override
        public void show(PlaybackData.Excerpt read, ViewerStream viewer) {
            // The checkpoint stands for every frame at its time; none of them follows it.
            FrameCursor last = FrameCursor.afterAllAt(barrier.elapsedNanos());
            if (!read.frames().isEmpty()) {
                last = FrameCursor.at(read.frames().getLast());
            }
            List<RawPacketFrame> frames = new ArrayList<>(read.checkpoint());
            frames.addAll(read.frames());
            viewer.rebuild(frames, new ShownPosition(targetNanos, last));
        }
    }

    /**
     * Moves the scene on by the frames since the last one shown.
     *
     * @param targetNanos the position
     * @param shown how far the viewer was served
     */
    record Advance(long targetNanos, ShownPosition shown) implements SceneRoute {

        @Override
        public Callable<PlaybackData.Excerpt> read(PlaybackData data) {
            return data.read(LiveEmission.unshownFrom(shown), targetNanos + 1L);
        }

        @Override
        public void show(PlaybackData.Excerpt read, ViewerStream viewer) {
            FrameCursor cursor = shown.cursor();
            List<RawPacketFrame> frames = read.frames().stream().filter(cursor::isBefore).toList();
            // Without new frames the cursor stays, or frames already shown would follow again.
            viewer.show(frames, PlaybackEmissionMode.RECONSTRUCTION, new ShownPosition(
                    targetNanos, frames.isEmpty() ? cursor : FrameCursor.at(frames.getLast())));
        }
    }
}
