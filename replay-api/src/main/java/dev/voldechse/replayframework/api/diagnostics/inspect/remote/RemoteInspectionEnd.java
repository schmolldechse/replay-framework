package dev.voldechse.replayframework.api.diagnostics.inspect.remote;

import java.util.Objects;

/**
 * How a session ended.
 *
 * @param reason why it ended
 * @param connections browser connections it accepted
 * @param packetsOpened packets whose contents it sent
 */
public record RemoteInspectionEnd(Reason reason, int connections, int packetsOpened) {

    /** Validates the reason. */
    public RemoteInspectionEnd {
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
        /** The server is shutting down. */
        SHUTDOWN
    }
}
