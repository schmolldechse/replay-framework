package dev.voldechse.replayframework.api.metadata;

import java.time.Instant;
import java.util.Objects;

/**
 * A state the metadata of a replay had, and what made it. Revision zero is the
 * state the recording left; every later one was made by a mutation.
 *
 * @param revision revision number, from zero
 * @param timestamp when the revision was made; for revision zero, when the
 *                  replay was created
 * @param operation what made the revision
 * @param snapshot complete metadata snapshot at this revision
 */
public record MetadataRevision(
        long revision,
        Instant timestamp,
        MetadataRevisionOperation operation,
        ReplayMetadata snapshot) {

    /** Validates revision numbering and snapshot consistency. */
    public MetadataRevision {
        if (revision < 0) {
            throw new IllegalArgumentException("revision must not be negative");
        }
        Objects.requireNonNull(timestamp, "timestamp");
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(snapshot, "snapshot");
        if (snapshot.revision() != revision) {
            throw new IllegalArgumentException("snapshot revision must match revision");
        }
        if ((operation == MetadataRevisionOperation.RECORDED) != (revision == 0)) {
            throw new IllegalArgumentException("exactly revision zero is RECORDED");
        }
    }
}
