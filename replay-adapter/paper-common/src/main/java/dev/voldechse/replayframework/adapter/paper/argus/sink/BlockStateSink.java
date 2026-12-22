package dev.voldechse.replayframework.adapter.paper.argus.sink;

import java.util.UUID;

/** Receives the block state observations of a watch. */
public interface BlockStateSink {

    /**
     * Publishes one native packet with the state of a block that the scene
     * does not show, such as the contents of a chest, on the server thread.
     *
     * @param observationId identity of the watch the block belongs to
     * @param world namespaced world key
     * @param packet native packet object that names its block
     */
    void publish(UUID observationId, String world, Object packet);
}
