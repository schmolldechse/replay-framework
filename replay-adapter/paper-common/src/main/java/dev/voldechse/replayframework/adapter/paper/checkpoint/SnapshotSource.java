package dev.voldechse.replayframework.adapter.paper.checkpoint;

import dev.voldechse.replayframework.adapter.CheckpointEncoder.CheckpointRequest;
import java.util.concurrent.CompletionStage;

/**
 * Detaches the state of a request's coverage as native packets, spread over
 * server ticks.
 */
public interface SnapshotSource {

    /**
     * @param request the checkpoint request
     * @return the detached state; the stage may complete on any thread
     */
    CompletionStage<CheckpointSnapshot> snapshot(CheckpointRequest request);

    /** The checkpoint descriptors this source can generate. */
    CheckpointCoverage coverage();
}
