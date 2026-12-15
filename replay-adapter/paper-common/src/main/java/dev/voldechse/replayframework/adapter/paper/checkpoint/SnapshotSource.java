package dev.voldechse.replayframework.adapter.paper.checkpoint;

import dev.voldechse.replayframework.adapter.CheckpointEncoder.CheckpointRequest;
import java.util.concurrent.CompletionStage;

/**
 * The version's access to the world for checkpoints: detaches the state of a
 * request's coverage, usually on the server thread, as native packets.
 */
public interface SnapshotSource {

    /**
     * @param request the checkpoint request
     * @return the detached state; the stage may complete on any thread
     */
    CompletionStage<CheckpointSnapshot> snapshot(CheckpointRequest request);

    /**
     * The checkpoint descriptors this source can generate.
     *
     * <p>The assembler validates this declaration against the registry. A
     * source that forgets a state fails at adapter start instead of writing an
     * incomplete checkpoint.</p>
     */
    CheckpointCoverage coverage();
}
