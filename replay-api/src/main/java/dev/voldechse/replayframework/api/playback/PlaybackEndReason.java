package dev.voldechse.replayframework.api.playback;

/**
 * Why a playback session ended. Reaching the end of the recording does not end
 * a session: it only changes its status to {@link PlaybackStatus#ENDED}, and
 * the viewer may still seek back.
 */
public enum PlaybackEndReason {
    /** The integration closed the session through {@link PlaybackSession#close()}. */
    CLOSED,
    /**
     * The viewer left the server. The framework closes the session itself and
     * delivers the completion on the server thread while the viewer is still
     * online, before Paper saves the player.
     */
    VIEWER_DISCONNECTED,
    /**
     * The server stops or the framework is disabled. The completion is
     * delivered on the server thread before the framework finishes disabling.
     */
    RUNTIME_SHUTDOWN,
    /**
     * The replay was deleted while it was played. A deletion on another server
     * that shares the catalog ends the session later, when this server learns
     * of it.
     *
     * @since 1.0
     */
    REPLAY_DELETED,
    /** Playback failed. The completion event carries the failure code. */
    FAILED;

    /**
     * Returns whether completions with this reason are delivered synchronously
     * on the thread that ends the session (the server thread) instead of the
     * event executor.
     *
     * @return true for {@link #VIEWER_DISCONNECTED} and {@link #RUNTIME_SHUTDOWN}
     */
    public boolean deliveredSynchronously() {
        return this == VIEWER_DISCONNECTED || this == RUNTIME_SHUTDOWN;
    }
}
