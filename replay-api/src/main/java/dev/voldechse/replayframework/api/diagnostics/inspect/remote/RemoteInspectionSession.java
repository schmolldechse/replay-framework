package dev.voldechse.replayframework.api.diagnostics.inspect.remote;

import dev.voldechse.replayframework.api.remote.RemoteSession;

/** A session in which browsers read the packets of a replay. */
public interface RemoteInspectionSession extends RemoteSession {

    /**
     * Packets whose contents the session has sent; final once it has ended.
     *
     * @return the count
     */
    int packetsOpened();
}
