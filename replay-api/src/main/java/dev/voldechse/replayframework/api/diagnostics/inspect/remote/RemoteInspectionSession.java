package dev.voldechse.replayframework.api.diagnostics.inspect.remote;

import dev.voldechse.replayframework.api.id.ReplayId;
import java.net.URI;
import java.util.concurrent.CompletionStage;

/** One replay opened for browsers. */
public interface RemoteInspectionSession extends AutoCloseable {

    /**
     * The inspected replay.
     *
     * @return its ID
     */
    ReplayId replayId();

    /**
     * The address a browser opens. It holds the key: show it only to the
     * one who started the session, and do not log it.
     *
     * @return the link of this session
     */
    URI link();

    /**
     * Completes when the session has ended.
     *
     * @return how it ended
     */
    CompletionStage<RemoteInspectionEnd> ended();

    /** Ends the session and disconnects its browsers. */
    @Override
    void close();
}
