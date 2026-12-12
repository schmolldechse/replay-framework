package dev.voldechse.replayframework.api.metadata.editor;

import dev.voldechse.replayframework.api.metadata.ReplayMetadata;
import dev.voldechse.replayframework.api.remote.RemoteSession;
import java.util.Optional;
import java.util.concurrent.CompletionStage;

/**
 * An editor of one replay's metadata. At most one proposal is open; a newer
 * one replaces it, and its code with it. Codes are compared without regard
 * to case.
 */
public interface MetadataEditorSession extends RemoteSession {

    /**
     * The open proposal with this code.
     *
     * @param code the code the browser shows
     * @return empty when no open proposal has this code
     */
    Optional<MetadataProposal> proposal(String code);

    /**
     * Writes the open proposal with this code as the next metadata revision.
     * The code is used up, whatever the outcome. Fails with an
     * {@link IllegalStateException} that says why when there is no such
     * proposal or the metadata changed since it was made.
     *
     * @param code the code of the proposal
     * @return the metadata as written
     */
    CompletionStage<ReplayMetadata> apply(String code);

    /**
     * Drops the open proposal with this code.
     *
     * @param code the code of the proposal
     * @return whether there was one
     */
    boolean discard(String code);
}
