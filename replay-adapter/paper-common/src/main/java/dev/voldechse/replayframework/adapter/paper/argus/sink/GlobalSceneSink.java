package dev.voldechse.replayframework.adapter.paper.argus.sink;

import java.util.UUID;

/** Receives the global scene packets of a watch, one native packet at a time. */
public interface GlobalSceneSink {

    /**
     * Publishes one native packet that belongs to no world, such as the
     * player list or the scoreboard, on the server thread.
     *
     * @param observationId identity of the watch the packet belongs to
     * @param packet native packet object
     */
    void publish(UUID observationId, Object packet);
}
