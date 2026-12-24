package dev.voldechse.replayframework.api.replay;

import dev.voldechse.replayframework.api.failure.ReplayException;
import dev.voldechse.replayframework.api.id.ReplayId;
import java.util.Objects;

/**
 * The catalog has no replay with this identifier.
 *
 * @since 1.0
 */
public final class ReplayNotFoundException extends ReplayException {
    private final transient ReplayId replayId;

    /**
     * Creates the failure for an ID the catalog does not know.
     *
     * @param replayId the unknown replay
     */
    public ReplayNotFoundException(ReplayId replayId) {
        super("replay not found: " + replayId, null);
        this.replayId = Objects.requireNonNull(replayId, "replayId");
    }

    /** {@return the unknown replay} */
    public ReplayId replayId() {
        return replayId;
    }
}
