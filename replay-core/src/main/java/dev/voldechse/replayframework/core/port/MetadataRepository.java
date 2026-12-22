package dev.voldechse.replayframework.core.port;

import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.metadata.MetadataConflictException;
import dev.voldechse.replayframework.api.metadata.MetadataRevisionOperation;
import dev.voldechse.replayframework.api.replay.ReplayNotFoundException;
import dev.voldechse.replayframework.api.replay.ReplayStateException;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.function.UnaryOperator;

/**
 * Internal persistence port for current metadata and its mutation history.
 *
 * <p>Only the current state is stored as such. A revision is stored as the
 * change that made it, with the state it replaced, so no state is stored
 * twice and the one the recording left stays in the history.</p>
 */
public interface MetadataRepository {

    /** Loads the current snapshot; it has revision zero as long as no mutation exists. */
    Optional<MetadataSnapshot> current(ReplayId replayId);

    /**
     * Loads revisions with the state each left, newest first. The last one is
     * revision zero, the state the recording left.
     *
     * @param replayId the replay
     * @param before only revisions below this one; empty to begin with the current
     * @param limit how many at most
     * @throws ReplayNotFoundException when the replay does not exist
     */
    List<MetadataRevisionRow> history(ReplayId replayId, OptionalLong before, int limit);

    /**
     * Makes the next revision in one transaction. The change is computed from
     * the state as it is when the transaction holds it; when it changes
     * nothing, no revision is made.
     *
     * @return the state afterwards
     * @throws MetadataConflictException when the replay is not at the expected revision
     */
    MetadataSnapshot apply(MetadataWrite command);

    /**
     * Changes the values of a replay that is still recorded, without a
     * revision: what the recording writes itself is part of what it leaves,
     * not a change somebody made to it. Repeating a change that is there
     * already changes nothing.
     *
     * @param replayId the replay
     * @param change computes the values from those stored when it is applied
     * @throws ReplayStateException when the recording has ended
     */
    void record(ReplayId replayId, UnaryOperator<Document> change);

    /** Immutable current metadata read model used between core and the database adapter. */
    record MetadataSnapshot(
            ReplayId replayId,
            String title,
            String description,
            long revision,
            Document values) {

        /** Validates the values. */
        public MetadataSnapshot {
            Objects.requireNonNull(replayId, "replayId");
            requireNonBlank(title, "title");
            Objects.requireNonNull(description, "description");
            if (revision < 0) {
                throw new IllegalArgumentException("revision must not be negative");
            }
            Objects.requireNonNull(values, "values");
        }
    }

    /** Immutable revision with the state it left. */
    record MetadataRevisionRow(
            long revision,
            Instant timestamp,
            MetadataRevisionOperation operation,
            MetadataSnapshot snapshot) {

        /** Validates revision numbering and snapshot consistency. */
        public MetadataRevisionRow {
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

    /**
     * Immutable atomic metadata write request.
     *
     * @param replayId the replay
     * @param expectedRevision the revision the change was made for
     * @param operation what kind of change it is
     * @param committedAt when it is made
     * @param change computes the next snapshot from the current one; returns
     *               the current one when nothing changes
     */
    record MetadataWrite(
            ReplayId replayId,
            long expectedRevision,
            MetadataRevisionOperation operation,
            Instant committedAt,
            UnaryOperator<MetadataSnapshot> change) {

        /** Validates the values. */
        public MetadataWrite {
            Objects.requireNonNull(replayId, "replayId");
            if (expectedRevision < 0) {
                throw new IllegalArgumentException("expectedRevision must not be negative");
            }
            Objects.requireNonNull(operation, "operation");
            if (operation == MetadataRevisionOperation.RECORDED) {
                throw new IllegalArgumentException("a change is not RECORDED");
            }
            Objects.requireNonNull(committedAt, "committedAt");
            Objects.requireNonNull(change, "change");
        }

        /**
         * The snapshot this write makes of the current one, which is returned
         * itself when nothing changes.
         *
         * @throws MetadataConflictException when it has another revision than expected
         */
        public MetadataSnapshot applyTo(MetadataSnapshot current) {
            if (current.revision() != expectedRevision) {
                throw new MetadataConflictException(replayId, expectedRevision, current.revision());
            }
            MetadataSnapshot next = change.apply(current);
            if (next.equals(current)) {
                return current;
            }
            if (!next.replayId().equals(replayId) || next.revision() != expectedRevision + 1) {
                throw new IllegalStateException("a metadata change must make the next revision of its replay");
            }
            return next;
        }
    }

    private static void requireNonBlank(String value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }
}
