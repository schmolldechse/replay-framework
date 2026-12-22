package dev.voldechse.replayframework.core.recording;

import dev.voldechse.replayframework.adapter.BarrierCheckpointRequest;
import dev.voldechse.replayframework.adapter.BarrierCheckpointResult.Contribution;
import dev.voldechse.replayframework.adapter.BarrierCheckpointResult;
import dev.voldechse.replayframework.adapter.CheckpointEncoder;
import dev.voldechse.replayframework.adapter.CapturePoint;
import dev.voldechse.replayframework.adapter.Coverage;
import dev.voldechse.replayframework.adapter.TrackTarget;
import dev.voldechse.replayframework.api.recording.ChunkLoadingPolicy;
import dev.voldechse.replayframework.format.RawPacketFrame;
import java.time.Duration;
import java.util.ArrayList;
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
        Map<TrackTarget, List<RawPacketFrame>> grouped = new LinkedHashMap<>();
        for (RawPacketFrame frame : frames) {
            TrackTarget target = frame.world().<TrackTarget>map(TrackTarget.World::new).orElseGet(TrackTarget.Global::new);
            grouped.computeIfAbsent(target, ignored -> new ArrayList<>()).add(frame);
        }
        List<Contribution> contributions = new ArrayList<>();
        grouped.forEach((target, list) -> contributions.add(new Contribution(target, list)));
        return new BarrierCheckpointResult(point, point, contributions);
    }

    /** A capture of explicit contributions over a window that opens and closes at one point. */
    static BarrierCheckpointResult of(long captureTimeNanos, long serverTick, Contribution... contributions) {
        CapturePoint point = new CapturePoint(captureTimeNanos, serverTick, 0);
        return new BarrierCheckpointResult(point, point, List.of(contributions));
    }

    /** A capture of nothing at the origin. */
    static BarrierCheckpointResult first() {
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
    static CheckpointEncoder emptyEncoder() {
        return encoder(first(), at(0L, 0L, List.of()));
    }

    static CheckpointScheduler scheduler(Duration interval, CheckpointEncoder encoder) {
        return new CheckpointScheduler(
                interval, encoder,
                () -> new BarrierCheckpointRequest(
                        Coverage.NOTHING, ChunkLoadingPolicy.LOADED_ONLY, List.of()));
    }
}
