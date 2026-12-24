package dev.voldechse.replayframework.database.postgresql.catalog;

import static dev.voldechse.replayframework.database.postgresql.schema.Tables.REPLAY;

import com.google.inject.Inject;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.query.ReplayPage;
import dev.voldechse.replayframework.api.query.ReplayQuery;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.api.replay.ReplayNotFoundException;
import dev.voldechse.replayframework.api.replay.ReplayStateException;
import dev.voldechse.replayframework.core.metadata.MetadataRegistry;
import dev.voldechse.replayframework.core.port.ReplayRepository;
import dev.voldechse.replayframework.database.postgresql.catalog.query.MetadataColumn;
import dev.voldechse.replayframework.database.postgresql.catalog.query.ReplayFilter;
import dev.voldechse.replayframework.database.postgresql.catalog.query.ReplayOrder;
import dev.voldechse.replayframework.database.postgresql.connection.Database;
import dev.voldechse.replayframework.database.postgresql.schema.tables.records.ReplayRecord;
import dev.voldechse.replayframework.storage.identity.StoreId;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import net.kyori.adventure.key.Key;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Record;
import org.jooq.impl.DSL;

/**
 * The catalog of the replays in PostgreSQL.
 *
 * <p>A change names the state it expects in its condition. The database finds and changes the row
 * in one statement, so no other change can happen in between. If there is no such row, {@link
 * #refusal} determines the reason.</p>
 */
public final class JooqReplayRepository implements ReplayRepository {

    private final Database database;
    private final MetadataRegistry registry;

    /** Uses the database and the metadata keys that can be searched for. */
    @Inject
    public JooqReplayRepository(Database database, MetadataRegistry registry) {
        this.database = Objects.requireNonNull(database, "database");
        this.registry = Objects.requireNonNull(registry, "registry");
    }

    @Override
    public ReplayRow create(ReplayCreate command) {
        return database.inTransaction(transaction -> transaction.insertInto(REPLAY)
                .set(REPLAY.ID, command.replayId())
                .set(REPLAY.TITLE, command.title())
                .set(REPLAY.DESCRIPTION, command.description())
                .set(REPLAY.STATUS, RecordingStatus.INITIALIZING)
                .set(REPLAY.ADAPTER_ID, command.adapterId())
                .set(REPLAY.PROTOCOL_VERSION, command.protocolVersion())
                .set(REPLAY.FORMAT_VERSION, command.formatVersion())
                .set(REPLAY.PAYLOAD_VERSION, command.payloadVersion())
                .set(REPLAY.CREATED_AT, command.createdAt())
                .set(REPLAY.METADATA, command.metadata())
                .returning()
                .fetchSingle(ReplayRows::read));
    }

    @Override
    public Optional<ReplayRow> find(ReplayId replayId) {
        return database.inTransaction(transaction -> transaction.selectFrom(REPLAY)
                .where(REPLAY.ID.eq(replayId))
                .fetchOptional(ReplayRows::read));
    }

    @Override
    public ReplayPage<ReplayRow> page(ReplayQuery query) {
        Condition filter = ReplayFilter.of(query, registry);
        ReplayOrder order = ReplayOrder.of(query, registry);
        Condition following = query.cursor().map(order::after).orElseGet(DSL::noCondition);
        return database.inTransaction(transaction -> {
            // One more than asked for tells whether there is another page.
            List<Record> found = transaction.select(REPLAY.fields())
                    .select(order.keys())
                    .from(REPLAY)
                    .where(filter)
                    .and(following)
                    .orderBy(order.fields())
                    .limit(query.limit() + 1L)
                    .fetch();
            List<Record> page = found.subList(0, Math.min(found.size(), query.limit()));
            return new ReplayPage<>(
                    page.stream().map(row -> ReplayRows.read(row.into(REPLAY))).toList(),
                    found.size() > page.size() ? Optional.of(order.cursorAfter(page.getLast())) : Optional.empty(),
                    query.countTotal()
                            ? OptionalLong.of(transaction.fetchCount(REPLAY, filter)) : OptionalLong.empty());
        });
    }

    @Override
    public List<String> metadataValues(Key key, int limit) {
        Field<String> value = MetadataColumn.text(key).as("value");
        return database.inTransaction(transaction -> transaction.selectDistinct(value)
                .from(REPLAY)
                .where(REPLAY.STATUS.eq(RecordingStatus.AVAILABLE))
                .and(MetadataColumn.holdsText(key))
                .orderBy(value)
                .limit(limit)
                .fetch(value));
    }

    @Override
    public ReplayRow transition(ReplayTransition command) {
        // Only what is set here is written. The rest of the row stays as it is.
        ReplayRecord changes = new ReplayRecord();
        changes.setStatus(command.nextStatus());
        command.startedAt().ifPresent(changes::setStartedAt);
        command.completedAt().ifPresent(changes::setCompletedAt);
        command.completionReason().ifPresent(changes::setCompletionReason);
        command.failure().ifPresent(failure -> {
            changes.setFailureCode(failure.code());
            changes.setFailureDescription(failure.description());
            changes.setCompletedAt(failure.completedAt());
        });
        command.metrics().ifPresent(metrics -> {
            changes.setDurationNanos(metrics.durationNanos());
            changes.setTotalBytes(metrics.totalBytes());
            changes.setPacketCount(metrics.packetCount());
            changes.setSegmentCount(metrics.segmentCount());
            changes.setCheckpointCount(metrics.checkpointCount());
            changes.setManifestSha256(metrics.manifestSha256());
        });
        return database.inTransaction(transaction -> transaction.update(REPLAY)
                .set(changes)
                .where(REPLAY.ID.eq(command.replayId()))
                .and(REPLAY.STATUS.eq(command.expectedStatus()))
                .returning()
                .fetchOptional(ReplayRows::read)
                .orElseThrow(() -> refusal(transaction, command.replayId(), command.expectedStatus())));
    }

    @Override
    public ReplayRow place(ReplayId replayId, StoreId store) {
        return database.inTransaction(transaction -> {
            ReplayRow placed = transaction.update(REPLAY)
                    .set(REPLAY.STORE_ID, DSL.coalesce(REPLAY.STORE_ID, DSL.val(store, REPLAY.STORE_ID)))
                    .where(REPLAY.ID.eq(replayId))
                    .and(REPLAY.STATUS.eq(RecordingStatus.FINALIZING))
                    .returning()
                    .fetchOptional(ReplayRows::read)
                    .orElseThrow(() -> refusal(transaction, replayId, RecordingStatus.FINALIZING));
            StoreId actual = placed.store().orElseThrow();
            if (!actual.equals(store)) {
                throw new IllegalStateException("replay " + replayId + " was placed in store " + actual);
            }
            return placed;
        });
    }

    @Override
    public void delete(ReplayId replayId) {
        database.inTransaction(transaction -> {
            int deleted = transaction.deleteFrom(REPLAY)
                    .where(REPLAY.ID.eq(replayId))
                    .and(REPLAY.STATUS.eq(RecordingStatus.DELETING))
                    .execute();
            if (deleted == 0) {
                throw refusal(transaction, replayId, RecordingStatus.DELETING);
            }
            return deleted;
        });
    }

    /** Why there was no replay to change: it does not exist, or it is in another state. */
    private static RuntimeException refusal(DSLContext transaction, ReplayId replayId, RecordingStatus expected) {
        return transaction.fetchExists(REPLAY, REPLAY.ID.eq(replayId))
                ? new ReplayStateException(replayId, expected)
                : new ReplayNotFoundException(replayId);
    }
}
