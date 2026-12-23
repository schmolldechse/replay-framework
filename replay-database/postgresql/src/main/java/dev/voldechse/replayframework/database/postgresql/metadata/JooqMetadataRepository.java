package dev.voldechse.replayframework.database.postgresql.metadata;

import static dev.voldechse.replayframework.database.postgresql.schema.Tables.METADATA_REVISION;
import static dev.voldechse.replayframework.database.postgresql.schema.Tables.REPLAY;

import com.google.inject.Inject;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.api.replay.ReplayNotFoundException;
import dev.voldechse.replayframework.api.replay.ReplayStateException;
import dev.voldechse.replayframework.core.port.MetadataRepository;
import dev.voldechse.replayframework.database.postgresql.connection.Database;
import dev.voldechse.replayframework.database.postgresql.metadata.MetadataHistory.Change;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import org.jooq.DSLContext;
import org.jooq.Record;
import org.jooq.Records;
import org.jooq.SelectQuery;

/**
 * The metadata of the replays in PostgreSQL.
 *
 * <p>The core computes a change from the state it finds. The row is therefore
 * held from reading it until the change is written: a person and the recording
 * may write at the same time, and neither may overwrite the other.</p>
 */
public final class JooqMetadataRepository implements MetadataRepository {

    private final Database database;

    /** Uses the database. */
    @Inject
    public JooqMetadataRepository(Database database) {
        this.database = Objects.requireNonNull(database, "database");
    }

    @Override
    public Optional<MetadataSnapshot> current(ReplayId replayId) {
        return database.inTransaction(transaction ->
                read(transaction, replayId, false).map(ReplayState::metadata));
    }

    @Override
    public List<MetadataRevisionRow> history(ReplayId replayId, OptionalLong before, int limit) {
        return database.inTransaction(transaction -> {
            ReplayState replay = read(transaction, replayId, false)
                    .orElseThrow(() -> new ReplayNotFoundException(replayId));
            MetadataHistory page = MetadataHistory.page(replay.metadata().revision(), before, limit);
            Map<Long, Change> changes = transaction
                    .select(METADATA_REVISION.CREATED_AT, METADATA_REVISION.OPERATION, METADATA_REVISION.REVISION,
                            METADATA_REVISION.PREVIOUS_TITLE, METADATA_REVISION.PREVIOUS_DESCRIPTION,
                            METADATA_REVISION.PREVIOUS_METADATA)
                    .from(METADATA_REVISION)
                    .where(METADATA_REVISION.REPLAY_ID.eq(replayId))
                    .and(METADATA_REVISION.REVISION.between(page.oldest(), page.newest() + 1))
                    .fetch(Records.mapping((createdAt, operation, revision, title, description, values) ->
                            new Change(createdAt, operation,
                                    new MetadataSnapshot(replayId, title, description, revision - 1, values))))
                    .stream()
                    .collect(Collectors.toMap(Change::revision, Function.identity()));
            return page.revisions(replay.metadata(), replay.createdAt(), changes);
        });
    }

    @Override
    public MetadataSnapshot apply(MetadataWrite command) {
        return database.inTransaction(transaction -> {
            MetadataSnapshot current = hold(transaction, command.replayId()).metadata();
            MetadataSnapshot next = command.applyTo(current);
            if (next == current) {
                return current;
            }
            transaction.update(REPLAY)
                    .set(REPLAY.TITLE, next.title())
                    .set(REPLAY.DESCRIPTION, next.description())
                    .set(REPLAY.METADATA, next.values())
                    .set(REPLAY.METADATA_REVISION, next.revision())
                    .where(REPLAY.ID.eq(command.replayId()))
                    .execute();
            transaction.insertInto(METADATA_REVISION)
                    .set(METADATA_REVISION.REPLAY_ID, command.replayId())
                    .set(METADATA_REVISION.REVISION, next.revision())
                    .set(METADATA_REVISION.CREATED_AT, command.committedAt())
                    .set(METADATA_REVISION.OPERATION, command.operation())
                    .set(METADATA_REVISION.PREVIOUS_TITLE, current.title())
                    .set(METADATA_REVISION.PREVIOUS_DESCRIPTION, current.description())
                    .set(METADATA_REVISION.PREVIOUS_METADATA, current.values())
                    .execute();
            return next;
        });
    }

    @Override
    public void record(ReplayId replayId, UnaryOperator<Document> change) {
        database.inTransaction(transaction -> {
            ReplayState replay = hold(transaction, replayId);
            if (!replay.isRecorded()) {
                throw new ReplayStateException(replayId, RecordingStatus.RECORDING);
            }
            Document current = replay.metadata().values();
            Document next = change.apply(current);
            if (next.equals(current)) {
                return 0;
            }
            return transaction.update(REPLAY)
                    .set(REPLAY.METADATA, next)
                    .where(REPLAY.ID.eq(replayId))
                    .execute();
        });
    }

    /** Reads a replay and keeps everybody else from changing it until the transaction ends. */
    private static ReplayState hold(DSLContext transaction, ReplayId replayId) {
        return read(transaction, replayId, true).orElseThrow(() -> new ReplayNotFoundException(replayId));
    }

    private static Optional<ReplayState> read(DSLContext transaction, ReplayId replayId, boolean hold) {
        SelectQuery<Record> query = transaction.selectQuery();
        query.addSelect(REPLAY.STATUS, REPLAY.CREATED_AT, REPLAY.TITLE, REPLAY.DESCRIPTION,
                REPLAY.METADATA_REVISION, REPLAY.METADATA);
        query.addFrom(REPLAY);
        query.addConditions(REPLAY.ID.eq(replayId));
        query.setForNoKeyUpdate(hold);
        return query.fetchOptional(row -> new ReplayState(row.get(REPLAY.STATUS), row.get(REPLAY.CREATED_AT),
                new MetadataSnapshot(replayId, row.get(REPLAY.TITLE), row.get(REPLAY.DESCRIPTION),
                        row.get(REPLAY.METADATA_REVISION), row.get(REPLAY.METADATA))));
    }

    /** What of a replay concerns its metadata. */
    private record ReplayState(RecordingStatus status, Instant createdAt, MetadataSnapshot metadata) {

        /** Whether its recording still writes. */
        boolean isRecorded() {
            return switch (status) {
                case INITIALIZING, RECORDING, FINALIZING -> true;
                case AVAILABLE, FAILED, DELETING -> false;
            };
        }
    }
}
