package dev.voldechse.replayframework.adapter.paper.checkpoint;

import dev.voldechse.replayframework.adapter.checkpoint.BarrierCheckpointRequest;
import java.util.concurrent.CompletionStage;

/**
 * Detaches the state of a barrier's tracks as native packets, spread over
 * server ticks.
 */
public interface SnapshotSource {

    /**
     * @param request the requested per-track contributions
     * @return the detached state; the stage may complete on any thread
     */
    CompletionStage<CheckpointSnapshot> snapshot(BarrierCheckpointRequest request);

    /** The checkpoint descriptors this source can generate. */
    CheckpointCoverage coverage();
}
