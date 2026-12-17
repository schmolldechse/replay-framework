package dev.voldechse.replayframework.api.contribution;

import dev.voldechse.replayframework.api.id.PlaybackSessionId;
import java.time.Duration;
import java.util.UUID;

/**
 * The playback a listener is told about.
 *
 * @since 1.0
 */
public interface DataPlayback {

    /**
     * @return the playback session
     * @since 1.0
     */
    PlaybackSessionId sessionId();

    /**
     * @return the viewer
     * @since 1.0
     */
    UUID viewerId();

    /**
     * @return where on the timeline the value belongs
     * @since 1.0
     */
    Duration position();

    /**
     * The identity a recorded player or entity has on the viewer's client.
     *
     * @param recorded the recorded UUID
     * @return the UUID the client knows
     * @since 1.0
     */
    UUID clientId(UUID recorded);

    /**
     * Sends the viewer a packet of the running server, with the recorded
     * identities moved into the replay's, like a packet of the replay.
     *
     * @param packet the packet
     * @throws IllegalArgumentException when the packet may not be contributed
     * @since 1.0
     */
    void send(Object packet);
}
