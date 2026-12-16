package dev.voldechse.replayframework.api.playback;

import dev.voldechse.replayframework.api.failure.ReplayException;
import dev.voldechse.replayframework.api.id.PlaybackSessionId;
import java.util.Objects;
import java.util.UUID;

/**
 * The viewer already watches a replay; close that session first.
 *
 * @since 1.0
 */
public final class ViewerBusyException extends ReplayException {
    private final UUID viewerId;
    private final transient PlaybackSessionId activeSession;

    /**
     * @param viewerId the viewer
     * @param activeSession the session the viewer watches
     */
    public ViewerBusyException(UUID viewerId, PlaybackSessionId activeSession) {
        super("viewer " + viewerId + " already has the playback session " + activeSession, null);
        this.viewerId = Objects.requireNonNull(viewerId, "viewerId");
        this.activeSession = Objects.requireNonNull(activeSession, "activeSession");
    }

    /** @return the viewer */
    public UUID viewerId() {
        return viewerId;
    }

    /** @return the session the viewer watches */
    public PlaybackSessionId activeSession() {
        return activeSession;
    }
}
