package dev.voldechse.replayframework.adapter.checkpoint;

import dev.voldechse.replayframework.adapter.capture.CapturePoint;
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
 * <p>Each track type is asked with its own {@link CheckpointTask}. The result
 * has one contribution per track.</p>
 */
public interface CheckpointEncoder {

    /**
     * Captures one checkpoint barrier.
     *
     * @param request what the checkpoint covers and which track types contribute
     * @return stage completed with the contributions and their window
     */
    CompletionStage<BarrierCheckpointResult> capture(BarrierCheckpointRequest request);
}
