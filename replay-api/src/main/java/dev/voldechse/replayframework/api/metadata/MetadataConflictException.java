package dev.voldechse.replayframework.api.metadata;

import dev.voldechse.replayframework.api.failure.ReplayException;
import dev.voldechse.replayframework.api.id.ReplayId;
import java.util.Objects;

/**
 * The metadata changed since it was read. Nothing was written. Read it again
 * and repeat the mutation against the current revision.
 *
 * @since 1.0
 */
public final class MetadataConflictException extends ReplayException {
    private final transient ReplayId replayId;
    /** The revision the change was made against. */
    private final long expectedRevision;
    /** The revision the metadata has. */
    private final long actualRevision;

    /**
     * Creates the failure of a change that was made against an older revision.
     *
     * @param replayId the replay
     * @param expectedRevision the revision the change was made against
     * @param actualRevision the revision the metadata has
     */
    public MetadataConflictException(ReplayId replayId, long expectedRevision, long actualRevision) {
        super("metadata of replay " + replayId + " is at revision " + actualRevision
                + ", not " + expectedRevision, null);
        this.replayId = Objects.requireNonNull(replayId, "replayId");
        this.expectedRevision = expectedRevision;
        this.actualRevision = actualRevision;
    }

    /** {@return the replay} */
    public ReplayId replayId() {
        return replayId;
    }

    /** {@return the revision the change was made against} */
    public long expectedRevision() {
        return expectedRevision;
    }

    /** {@return the revision the metadata has} */
    public long actualRevision() {
        return actualRevision;
    }
}
