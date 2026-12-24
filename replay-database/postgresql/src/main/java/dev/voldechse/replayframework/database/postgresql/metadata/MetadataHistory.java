package dev.voldechse.replayframework.database.postgresql.metadata;

import dev.voldechse.replayframework.api.metadata.MetadataRevisionOperation;
import dev.voldechse.replayframework.core.port.MetadataRepository.MetadataRevisionRow;
import dev.voldechse.replayframework.core.port.MetadataRepository.MetadataSnapshot;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.stream.LongStream;

/**
 * A page of the history. The table holds changes and with each the state it
 * replaced, so the state of a revision stands with the change after it, and
 * the current one with the replay.
 *
 * @param oldest the oldest revision of the page
 * @param newest the newest one, below the oldest when the page is empty
 */
record MetadataHistory(long oldest, long newest) {

    /**
     * A row of the table {@code metadata_revision}.
     *
     * @param replaced the state before the change, which has the revision before it
     */
    record Change(Instant createdAt, MetadataRevisionOperation operation, MetadataSnapshot replaced) {

        long revision() {
            return replaced.revision() + 1;
        }
    }

    /**
     * Which revisions a page has.
     *
     * @param current the revision the replay is at
     * @param before the page has older ones only, empty to begin with the current one
     */
    static MetadataHistory page(long current, OptionalLong before, int limit) {
        if (limit < 1) {
            throw new IllegalArgumentException("limit must be positive");
        }
        long newest = Math.min(current, before.orElse(Long.MAX_VALUE) - 1);
        return new MetadataHistory(Math.max(0, newest - limit + 1), newest);
    }

    /**
     * Puts the revisions of the page together, newest first.
     *
     * @param changes those from the oldest revision to the one after the newest, by revision
     */
    List<MetadataRevisionRow> revisions(MetadataSnapshot current, Instant recordedAt, Map<Long, Change> changes) {
        return LongStream.iterate(newest, revision -> revision >= oldest, revision -> revision - 1)
                .mapToObj(revision -> {
                    MetadataSnapshot state = revision == current.revision()
                            ? current : change(changes, revision + 1).replaced();
                    if (revision == 0) {
                        return new MetadataRevisionRow(0, recordedAt, MetadataRevisionOperation.RECORDED, state);
                    }
                    Change change = change(changes, revision);
                    return new MetadataRevisionRow(revision, change.createdAt(), change.operation(), state);
                })
                .toList();
    }

    private static Change change(Map<Long, Change> changes, long revision) {
        Change change = changes.get(revision);
        if (change == null) {
            throw new IllegalStateException("metadata revision " + revision + " is missing");
        }
        return change;
    }
}
