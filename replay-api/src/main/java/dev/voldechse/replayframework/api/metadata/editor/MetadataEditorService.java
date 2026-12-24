package dev.voldechse.replayframework.api.metadata.editor;

import dev.voldechse.replayframework.api.id.ReplayId;
import java.util.concurrent.CompletionStage;

/**
 * Opens editors of replay metadata that browsers use through a relay.
 *
 * <p>Anyone who has the link of a session can read the metadata and its
 * history and propose a change. Checking who may start a session, who may
 * confirm a proposal, ending the session when they leave and recording it is
 * the caller's task.</p>
 */
public interface MetadataEditorService {

    /**
     * Whether the configuration allows editors.
     *
     * @return {@code false} when {@link #start} always fails
     */
    boolean available();

    /**
     * Opens a session at the relay for one replay. Fails with an
     * {@link IllegalStateException} that says why when the metadata holds
     * keys that are not registered here.
     *
     * @param replayId a replay of the catalog
     * @param listener told about browsers and proposals, called off the
     *                 server thread
     * @return the session, which ends by itself when nobody uses it
     */
    CompletionStage<MetadataEditorSession> start(ReplayId replayId, MetadataEditorListener listener);
}
