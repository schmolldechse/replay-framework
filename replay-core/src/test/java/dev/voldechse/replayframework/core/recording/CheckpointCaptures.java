package dev.voldechse.replayframework.core.recording;

import dev.voldechse.replayframework.adapter.BarrierCheckpointRequest;
import dev.voldechse.replayframework.adapter.BarrierCheckpointResult;
import dev.voldechse.replayframework.adapter.CheckpointEncoder;
import dev.voldechse.replayframework.adapter.CheckpointEncoder.CapturePoint;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.track.TrackKey;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

/** Checkpoint captures and schedulers for tests of the recording writer. */
final class CheckpointCaptures {

    /** The point the first checkpoint of a test recording closes at: replay time zero. */
    static final CapturePoint ORIGIN = new CapturePoint(0L, 0L, 0);

    private CheckpointCaptures() {
    }

    /** A capture of scene frames over a window that opens and closes at one point. */
    static BarrierCheckpointResult at(long captureTimeNanos, long serverTick, List<RawPacketFrame> frames) {
        CapturePoint point = new CapturePoint(captureTimeNanos, serverTick, 0);
        Map<TrackKey, List<RawPacketFrame>> grouped = new LinkedHashMap<>();
        for (RawPacketFrame frame : frames) {
            TrackKey key = TrackKey.scene(frame.world());
            grouped.computeIfAbsent(key, ignored -> new java.util.ArrayList<>()).add(frame);
        }
        Map<TrackKey, BarrierCheckpointResult.Contribution> contributions = new LinkedHashMap<>();
        grouped.forEach((key, list) -> contributions.put(key, new BarrierCheckpointResult.Scene(key, list)));
        return new BarrierCheckpointResult(point, point, contributions);
    }

    /** A capture of explicit contributions over a window that opens and closes at one point. */
    static BarrierCheckpointResult at(
            long captureTimeNanos,
            long serverTick,
            Map<TrackKey, BarrierCheckpointResult.Contribution> contributions) {
        CapturePoint point = new CapturePoint(captureTimeNanos, serverTick, 0);
        return new BarrierCheckpointResult(point, point, contributions);
    }

    /** A capture of nothing at the origin. */
    static BarrierCheckpointResult first() {
        return new BarrierCheckpointResult(ORIGIN, ORIGIN, Map.of());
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
    static CheckpointEncoder emptyEncoder() {
        return encoder(first(), at(0L, 0L, List.of()));
    }

    static CheckpointScheduler scheduler(Duration interval, CheckpointEncoder encoder) {
        return new CheckpointScheduler(
                interval, encoder,
                tracks -> new BarrierCheckpointRequest(List.of()));
    }
}
