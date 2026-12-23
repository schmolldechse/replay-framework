package dev.voldechse.replayframework.database.postgresql.lease;

import static dev.voldechse.replayframework.database.postgresql.schema.Tables.RECORDING_LEASE;
import static dev.voldechse.replayframework.database.postgresql.schema.Tables.REPLAY;

import com.google.inject.Inject;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.api.replay.ReplayNotFoundException;
import dev.voldechse.replayframework.core.port.LeaseRepository;
import dev.voldechse.replayframework.database.postgresql.connection.Database;
import dev.voldechse.replayframework.database.postgresql.schema.tables.records.RecordingLeaseRecord;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;

/** The recording leases in PostgreSQL. */
public final class JooqLeaseRepository implements LeaseRepository {

    private final Database database;

    /** Uses the database. */
    @Inject
    public JooqLeaseRepository(Database database) {
        this.database = Objects.requireNonNull(database, "database");
    }

    @Override
    public LeaseRow acquire(LeaseAcquire command) {
        return database.inTransaction(transaction -> {
            requireRecording(transaction, command.replayId());
            // Takes over an expired lease. One that still runs does not meet the
            // condition: it stays as it is, and no row comes back.
            return transaction.insertInto(RECORDING_LEASE)
                    .set(RECORDING_LEASE.REPLAY_ID, command.replayId())
                    .set(RECORDING_LEASE.RUNTIME_INSTANCE_ID, command.runtimeInstanceId())
                    .set(RECORDING_LEASE.ACQUIRED_AT, command.acquiredAt())
                    .set(RECORDING_LEASE.HEARTBEAT_AT, command.heartbeatAt())
                    .set(RECORDING_LEASE.EXPIRES_AT, command.expiresAt())
                    .onConflict(RECORDING_LEASE.REPLAY_ID)
                    .doUpdate()
                    .setNonKeyToExcluded()
                    .where(RECORDING_LEASE.EXPIRES_AT.le(DSL.excluded(RECORDING_LEASE.ACQUIRED_AT)))
                    .returning()
                    .fetchOptional(JooqLeaseRepository::read)
                    .orElseThrow(() -> new LeaseAlreadyHeldException(command.replayId()));
        });
    }

    /** Holds the replay, so that its recording cannot end while the lease is given. */
    private static void requireRecording(DSLContext transaction, ReplayId replayId) {
        RecordingStatus status = transaction.select(REPLAY.STATUS)
                .from(REPLAY)
                .where(REPLAY.ID.eq(replayId))
                .forNoKeyUpdate()
                .fetchOptional(REPLAY.STATUS)
                .orElseThrow(() -> new ReplayNotFoundException(replayId));
        switch (status) {
            case INITIALIZING, RECORDING, FINALIZING -> { }
            case AVAILABLE, FAILED, DELETING -> throw new LeaseNotActiveException(replayId);
        }
    }

    @Override
    public boolean renew(LeaseRenew command) {
        return database.inTransaction(transaction -> transaction.update(RECORDING_LEASE)
                .set(RECORDING_LEASE.HEARTBEAT_AT, command.heartbeatAt())
                .set(RECORDING_LEASE.EXPIRES_AT, command.expiresAt())
                .where(RECORDING_LEASE.REPLAY_ID.eq(command.replayId()))
                .and(RECORDING_LEASE.RUNTIME_INSTANCE_ID.eq(command.runtimeInstanceId()))
                .and(RECORDING_LEASE.EXPIRES_AT.gt(command.heartbeatAt()))
                .execute()) == 1;
    }

    @Override
    public boolean release(ReplayId replayId, UUID runtimeInstanceId) {
        return database.inTransaction(transaction -> transaction.deleteFrom(RECORDING_LEASE)
                .where(RECORDING_LEASE.REPLAY_ID.eq(replayId))
                .and(RECORDING_LEASE.RUNTIME_INSTANCE_ID.eq(runtimeInstanceId))
                .execute()) == 1;
    }

    @Override
    public List<LeaseRow> findExpired(Instant now) {
        return database.inTransaction(transaction -> transaction.selectFrom(RECORDING_LEASE)
                .where(RECORDING_LEASE.EXPIRES_AT.le(now))
                .orderBy(RECORDING_LEASE.EXPIRES_AT, RECORDING_LEASE.REPLAY_ID)
                .fetch(JooqLeaseRepository::read));
    }

    private static LeaseRow read(RecordingLeaseRecord row) {
        return new LeaseRow(row.getReplayId(), row.getRuntimeInstanceId(), row.getAcquiredAt(),
                row.getHeartbeatAt(), row.getExpiresAt());
    }
}
