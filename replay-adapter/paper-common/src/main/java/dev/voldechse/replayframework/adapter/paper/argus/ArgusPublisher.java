package dev.voldechse.replayframework.adapter.paper.argus;

import dev.voldechse.replayframework.adapter.CaptureSubject;
import java.util.UUID;

/** Receives the merged scene of a watch, one native packet at a time. */
public interface ArgusPublisher {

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

    /**
     * Publishes one native packet that belongs to no world, such as the
     * player list, on the server thread.
     *
     * @param observationId identity of the watch the packet belongs to
     * @param packet native packet object
     */
    void publishGlobal(UUID observationId, Object packet);

    /**
     * Publishes one native packet of a subject's state on the server thread.
     *
     * @param observationId identity of the watch the subject belongs to
     * @param subject the subject
     * @param packet native packet object
     */
    void publishState(UUID observationId, CaptureSubject subject, Object packet);

    /**
     * Publishes that a subject became part of the watch's recording or left
     * it, on the server thread. It comes before the first packet of its state
     * and after the last.
     *
     * @param observationId identity of the watch the subject belongs to
     * @param subject the subject
     * @param present {@code true} when it entered, {@code false} when it left
     */
    void publishPresence(UUID observationId, CaptureSubject subject, boolean present);

    /**
     * Publishes one native packet with the state of a block that the scene
     * does not show, such as the contents of a chest, on the server thread.
     *
     * @param observationId identity of the watch the block belongs to
     * @param world namespaced world key
     * @param packet native packet object that names its block
     */
    void publishBlockState(UUID observationId, String world, Object packet);

    /** Reports that a scene ended, so state kept under its identity can be dropped. */
    void sceneClosed(UUID sceneId);
}
