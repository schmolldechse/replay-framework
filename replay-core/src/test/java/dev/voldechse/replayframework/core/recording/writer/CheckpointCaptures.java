package dev.voldechse.replayframework.core.recording.writer;

import dev.voldechse.replayframework.adapter.capture.CapturePoint;
import dev.voldechse.replayframework.adapter.capture.Coverage;
import dev.voldechse.replayframework.adapter.capture.TrackTarget;
import dev.voldechse.replayframework.adapter.checkpoint.BarrierCheckpointRequest;
import dev.voldechse.replayframework.adapter.checkpoint.BarrierCheckpointResult;
import dev.voldechse.replayframework.adapter.checkpoint.BarrierCheckpointResult.Contribution;
import dev.voldechse.replayframework.adapter.checkpoint.CheckpointEncoder;
import dev.voldechse.replayframework.api.recording.ChunkLoadingPolicy;
import dev.voldechse.replayframework.format.RawPacketFrame;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

/** Checkpoint captures and schedulers for tests of the recording writer. */
public final class CheckpointCaptures {

    /** The point the first checkpoint of a test recording closes at: replay time zero. */
    static final CapturePoint ORIGIN = new CapturePoint(0L, 0L, 0);

    private CheckpointCaptures() {
    }

    /** A capture of global frames over a window that opens and closes at one point. */
    static BarrierCheckpointResult at(long captureTimeNanos, long serverTick, List<RawPacketFrame> frames) {
        return of(captureTimeNanos, serverTick, Contribution.whole(new TrackTarget.Global(), frames));
    }

    /** A capture of explicit contributions over a window that opens and closes at one point. */
    static BarrierCheckpointResult of(long captureTimeNanos, long serverTick, Contribution... contributions) {
        CapturePoint point = new CapturePoint(captureTimeNanos, serverTick, 0);
        return new BarrierCheckpointResult(point, point, List.of(contributions));
    }

    /** A capture of nothing that closes at a time of the capture clock. */
    public static BarrierCheckpointResult closingAt(long captureTimeNanos) {
        return at(captureTimeNanos, 0L, List.of());
    }

    /** A capture of nothing at the origin. */
    public static BarrierCheckpointResult first() {
        return new BarrierCheckpointResult(ORIGIN, ORIGIN, List.of());
    }

    /**
     * An encoder that answers its first capture with the first checkpoint
     * and every later one with the next of the given captures; the last
     * repeats.
     */
    static CheckpointEncoder encoder(BarrierCheckpointResult first, BarrierCheckpointResult... later) {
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
    public static CheckpointEncoder emptyEncoder() {
        return encoder(first(), at(0L, 0L, List.of()));
    }

    /** Runs a recording until everything in the queue is written, and ends it then. */
    static void runThenEnd(RecordingSegmentAppender appender, SessionPacketQueue queue) throws InterruptedException {
        Thread writer = appender.startWriter();
        while (writer.isAlive() && (queue.queuedBytes() > 0L || writer.getState() != Thread.State.WAITING)) {
            Thread.sleep(1L);
        }
        queue.closeForEnqueue();
        writer.join();
    }

    static CheckpointScheduler scheduler(Duration interval, CheckpointEncoder encoder) {
        return new CheckpointScheduler(
                interval, encoder,
                () -> new BarrierCheckpointRequest(
                        Coverage.NOTHING, ChunkLoadingPolicy.LOADED_ONLY, List.of()));
    }
}
