package dev.voldechse.replayframework.core.playback.timeline;

import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.core.playback.buffer.BufferWindow;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

/** The data of a playback in memory: one checkpoint for every barrier, and the frames after them. */
public class TestData implements PlaybackData {

    final List<RawPacketFrame> checkpoint;
    final List<RawPacketFrame> frames;
    final long durationNanos;
    /** Whether the frames are in memory. */
    boolean loaded = true;
    /** Thrown when frames are asked for. */
    RuntimeException unreadable;
    BarrierTimeline.Barrier restoredAt;
    final List<Long> moves = new ArrayList<>();
    public int closes;

    public TestData(Duration duration, List<RawPacketFrame> checkpoint, List<RawPacketFrame> frames) {
        this.durationNanos = duration.toNanos();
        this.checkpoint = List.copyOf(checkpoint);
        this.frames = List.copyOf(frames);
    }

    @Override
    public void move(long positionNanos, PlaybackSpeed speed) {
        moves.add(positionNanos);
    }

    @Override
    public boolean holds(long startNanos, long endNanos) {
        if (unreadable != null) {
            throw unreadable;
        }
        return loaded;
    }

    @Override
    public List<RawPacketFrame> framesBetween(long startNanos, long endNanos) {
        return frames.stream()
                .filter(frame -> frame.elapsedNanos() >= startNanos && frame.elapsedNanos() < endNanos)
                .toList();
    }

    @Override
    public BufferWindow window(long positionNanos) {
        return loaded ? new BufferWindow(0L, durationNanos) : new BufferWindow(positionNanos, positionNanos);
    }

    /** What restores the scene. Frames at the barrier's own time belong to the checkpoint. */
    @Override
    public Callable<Excerpt> restore(BarrierTimeline.Barrier barrier, long endNanos) {
        restoredAt = barrier;
        List<RawPacketFrame> after = framesBetween(barrier.elapsedNanos() + 1L, endNanos);
        return () -> new Excerpt(checkpoint, after, () -> {
        });
    }

    @Override
    public Callable<Excerpt> read(long startNanos, long endNanos) {
        List<RawPacketFrame> between = framesBetween(startNanos, endNanos);
        return () -> new Excerpt(List.of(), between, () -> {
        });
    }

    @Override
    public void close() {
        closes++;
    }
}
