package dev.voldechse.replayframework.adapter;

import java.util.Objects;
import java.util.concurrent.CompletionStage;

/**
 * Adapter port for creating the checkpoint of one barrier, the initial one
 * included.
 *
 * <p>A checkpoint is taken over a window. The adapter detaches what cannot be
 * spread at the {@link CapturePoint opening point}, then reads the rest, such
 * as the chunks, over the following ticks within a tick budget, and ends the
 * window at the {@link CapturePoint closing point}. The core folds every frame
 * of the window into the checkpoint, so it describes the state at the closing
 * point.</p>
 *
 * <p>Each track contributes a typed {@link CheckpointTask}; the result keeps
 * the contributions separate per track while sharing the barrier's window.</p>
 */
public interface CheckpointEncoder {

    /**
     * Captures one checkpoint barrier.
     *
     * @param request the validated tasks of the tracks at this barrier
     * @return stage completed with the separated frame contributions and their window
     */
    CompletionStage<BarrierCheckpointResult> capture(BarrierCheckpointRequest request);

    /** Ordered process-clock point in capture publication order. */
    record CapturePoint(long captureTimeNanos, long serverTick, int sequence) {
        public CapturePoint {
            if (serverTick < 0L) {
                throw new IllegalArgumentException("serverTick must not be negative");
            }
            if (sequence < 0) {
                throw new IllegalArgumentException("sequence must not be negative");
            }
        }
    }
}
