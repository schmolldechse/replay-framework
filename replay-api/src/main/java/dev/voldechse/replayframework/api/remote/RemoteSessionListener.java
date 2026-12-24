package dev.voldechse.replayframework.api.remote;

/** Receives the browsers of a session. */
@FunctionalInterface
public interface RemoteSessionListener {

    /**
     * A browser has connected with the key of the link.
     *
     * @param browsers browsers connected now, this one included
     */
    void browserConnected(int browsers);
}
