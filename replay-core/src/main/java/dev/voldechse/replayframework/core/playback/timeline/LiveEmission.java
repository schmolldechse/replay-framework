package dev.voldechse.replayframework.core.playback.timeline;

import dev.voldechse.replayframework.adapter.playback.viewer.FrameCursor;
import dev.voldechse.replayframework.adapter.playback.viewer.PlaybackEmissionMode;
import dev.voldechse.replayframework.adapter.playback.viewer.ShownPosition;
import dev.voldechse.replayframework.adapter.playback.viewer.ViewerStream;
import dev.voldechse.replayframework.core.playback.metrics.PlaybackObserver;
import dev.voldechse.replayframework.format.RawPacketFrame;
import java.util.List;
import java.util.Objects;

/** Shows the viewer the frames that become due while a replay plays. */
final class LiveEmission {

    private static final int MAX_FRAMES_AT_ONCE = 1024;

    private final PlaybackData data;
    private final ViewerStream viewer;
    private final PlaybackObserver observer;

    LiveEmission(PlaybackData data, ViewerStream viewer, PlaybackObserver observer) {
        this.data = Objects.requireNonNull(data, "data");
        this.viewer = Objects.requireNonNull(viewer, "viewer");
        this.observer = Objects.requireNonNull(observer, "observer");
    }

    /** What came of showing the frames up to a position. */
    enum Outcome {
        /** The viewer was shown everything up to the position. */
        COMPLETE,
        /** There were more frames than are shown at once. The rest is due now. */
        MORE,
        /** The frames are not in memory yet. Nothing was shown. */
        MISSING
    }

    /** Shows the frames up to a position that were not shown yet. */
    Outcome showUpTo(long positionNanos) {
        ShownPosition shown = viewer.shownPosition();
        FrameCursor cursor = shown.cursor();
        long from = unshownFrom(shown);
        long to = Math.max(from, positionNanos) + 1L;
        long asked = System.nanoTime();
        if (!data.holds(from, to)) {
            return Outcome.MISSING;
        }
        List<RawPacketFrame> found = data.framesBetween(from, to);
        observer.framesQueried(System.nanoTime() - asked, found.size());
        List<RawPacketFrame> due = found.stream().filter(cursor::isBefore).toList();
        if (due.size() > MAX_FRAMES_AT_ONCE) {
            RawPacketFrame last = due.get(MAX_FRAMES_AT_ONCE - 1);
            // More frames with the time of the last one may follow. Only the frames before it are
            // complete.
            show(due.subList(0, MAX_FRAMES_AT_ONCE), positionNanos,
                    Math.max(shown.positionNanos(), last.elapsedNanos() - 1L));
            return Outcome.MORE;
        }
        if (due.isEmpty()) {
            viewer.show(due, PlaybackEmissionMode.LIVE, new ShownPosition(positionNanos, cursor));
        } else {
            show(due, positionNanos, positionNanos);
        }
        return Outcome.COMPLETE;
    }

    /** The time of the first frame that may not have been shown yet. */
    static long unshownFrom(ShownPosition shown) {
        return Math.max(shown.positionNanos(), shown.cursor().elapsedNanos());
    }

    private void show(List<RawPacketFrame> frames, long positionNanos, long throughNanos) {
        FrameCursor last = FrameCursor.at(frames.getLast());
        viewer.show(frames, PlaybackEmissionMode.LIVE, new ShownPosition(throughNanos, last));
        observer.framesEmitted(frames.size(), positionNanos - last.elapsedNanos());
    }
}
