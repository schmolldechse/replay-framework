package dev.voldechse.replayframework.api.diagnostics.inspect.remote;

import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.remote.RemoteSessionListener;
import java.util.concurrent.CompletionStage;

/**
 * Opens inspections that browsers read through a relay.
 *
 * <p>Anyone who has the link of a session can read the replay's packets
 * while the session lasts. Checking who may start one, telling them who
 * connects, ending it when they leave and recording it is the caller's
 * task.</p>
 */
public interface RemoteInspectionService {

    /**
     * Whether the configuration allows remote inspections.
     *
     * @return {@code false} when {@link #start} always fails
     */
    boolean available();

    /**
     * Opens a replay and a session at the relay.
     *
     * @param replayId a published replay
     * @param listener told about browsers, called off the server thread
     * @return the session, which ends by itself when nobody uses it
     */
    CompletionStage<RemoteInspectionSession> start(ReplayId replayId, RemoteSessionListener listener);
}
