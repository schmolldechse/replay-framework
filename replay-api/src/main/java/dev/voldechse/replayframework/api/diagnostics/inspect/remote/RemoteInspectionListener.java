package dev.voldechse.replayframework.api.diagnostics.inspect.remote;

/** Told about the browsers of a session. */
@FunctionalInterface
public interface RemoteInspectionListener {

    /**
     * A browser has connected with the key of the link.
     *
     * @param browsers browsers connected now, this one included
     */
    void browserConnected(int browsers);
}
