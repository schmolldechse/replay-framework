package dev.voldechse.replayframework.core.recording;

import dev.voldechse.replayframework.adapter.CheckpointEncoder;
import dev.voldechse.replayframework.adapter.CheckpointEncoder.CapturePoint;
import dev.voldechse.replayframework.adapter.CheckpointEncoder.CheckpointCapture;
import dev.voldechse.replayframework.api.recording.RecordingScope;
import dev.voldechse.replayframework.format.RawPacketFrame;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

/** Checkpoint captures and schedulers for tests of the recording writer. */
final class CheckpointCaptures {

    /** The point the first checkpoint of a test recording closes at: replay time zero. */
    static final CapturePoint ORIGIN = new CapturePoint(0L, 0L, 0);

    private CheckpointCaptures() {
    }

    /** A capture of the given frames over a window that opens and closes at one point. */
    static CheckpointCapture at(long captureTimeNanos, long serverTick, List<RawPacketFrame> frames) {
        CapturePoint point = new CapturePoint(captureTimeNanos, serverTick, 0);
        return new CheckpointCapture(point, point, frames, List.of(), List.of());
    }

    /** A capture of nothing at the origin. */
    static CheckpointCapture first() {
        return new CheckpointCapture(ORIGIN, ORIGIN, List.of(), List.of(), List.of());
    }

    /**
     * An encoder that answers its first capture with the first checkpoint
     * and every later one with the next of the given captures; the last
     * repeats.
     */
    static CheckpointEncoder encoder(CheckpointCapture first, CheckpointCapture... later) {
        AtomicInteger calls = new AtomicInteger();
        return request -> {
            int call = calls.getAndIncrement();
            if (call == 0) {
                return CompletableFuture.completedFuture(first);
            }
            return CompletableFuture.completedFuture(later[Math.min(call - 1, later.length - 1)]);
        };
    }

    /** An encoder whose captures never contain anything and close right at the trigger. */
    static CheckpointEncoder emptyEncoder() {
        return encoder(first(), at(0L, 0L, List.of()));
    }

    static CheckpointScheduler scheduler(Duration interval, CheckpointEncoder encoder) {
        return new CheckpointScheduler(
                interval, encoder,
                () -> new CheckpointEncoder.CheckpointRequest(RecordingScope.builder().build()));
    }
}
