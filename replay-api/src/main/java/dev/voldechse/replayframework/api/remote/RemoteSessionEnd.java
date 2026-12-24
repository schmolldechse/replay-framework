package dev.voldechse.replayframework.api.remote;

import java.util.Objects;

/**
 * How a session ended.
 *
 * @param reason why it ended
 * @param connections browser connections it accepted
 */
public record RemoteSessionEnd(Reason reason, int connections) {

    /** Validates the reason. */
    public RemoteSessionEnd {
        Objects.requireNonNull(reason, "reason");
    }

    /** Why a session ends. */
    public enum Reason {
        /** It was closed by the caller. */
        STOPPED,
        /** No browser connected in time. */
        NO_BROWSER,
        /** The last browser left and none came back in time. */
        BROWSERS_GONE,
        /** The browsers asked for nothing for the idle timeout. */
        IDLE,
        /** The connection to the relay broke. */
        RELAY_LOST,
        /**
         * The replay of the session was deleted.
         *
         * @since 1.0
         */
        REPLAY_DELETED,
        /** The server is shutting down. */
        SHUTDOWN
    }
}
