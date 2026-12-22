package dev.voldechse.replayframework.adapter.paper.argus.sink;

import java.util.UUID;

/** Receives the merged world scene packets of a watch, one native packet at a time. */
public interface WorldSceneSink {

    /**
     * Publishes one scene packet on the server thread.
     *
     * @param observationId identity of the watch the packet belongs to
     * @param sceneId stable identity of that watch's scene in one world,
     *                usable wherever packet-owned capture state is keyed by
     *                a connection
     * @param world namespaced world key
     * @param packet native packet object
     */
    void publish(UUID observationId, UUID sceneId, String world, Object packet);

    /** Reports that a scene ended, so state kept under its identity can be dropped. */
    void sceneClosed(UUID sceneId);
}
