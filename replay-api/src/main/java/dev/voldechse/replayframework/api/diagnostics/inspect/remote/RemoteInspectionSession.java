package dev.voldechse.replayframework.api.diagnostics.inspect.remote;

import dev.voldechse.replayframework.api.remote.RemoteSession;

/** A session in which browsers read the packets of a replay. */
public interface RemoteInspectionSession extends RemoteSession {

    /**
     * Returns how many packets the session has shown. The number is final once the session has
     * ended.
     *
     * @return the count
     */
    int packetsOpened();
}
