package dev.voldechse.replayframework.api.metadata.editor;

import dev.voldechse.replayframework.api.failure.ReplayException;

/**
 * No open proposal has this code: it was applied, discarded or replaced.
 *
 * @since 1.0
 */
public final class ProposalNotFoundException extends ReplayException {
    /** Creates the failure. */
    public ProposalNotFoundException() {
        super("no open proposal has this code", null);
    }
}
