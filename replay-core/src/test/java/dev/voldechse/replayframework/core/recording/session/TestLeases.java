package dev.voldechse.replayframework.core.recording.session;

import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.core.port.LeaseRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

/** A lease manager whose leases always succeed, for tests of the recording composition. */
final class TestLeases {

    private TestLeases() {
    }

    /** A lease manager that grants and releases every lease at once. */
    static RecordingLeaseManager manager() {
        return new RecordingLeaseManager(
                new Granting(),
                Clock.fixed(Instant.parse("2026-08-25T10:00:00Z"), ZoneOffset.UTC),
                Duration.ofSeconds(30),
                Duration.ofSeconds(10),
                UUID.fromString("55555555-5555-5555-5555-555555555555"));
    }

    /** Grants, renews and releases every lease. */
    private static final class Granting implements LeaseRepository {
        @Override
        public LeaseRow acquire(LeaseAcquire command) {
            return new LeaseRow(
                    command.replayId(),
                    command.runtimeInstanceId(),
                    command.acquiredAt(),
                    command.heartbeatAt(),
                    command.expiresAt(),
                    0L);
        }

        @Override
        public boolean renew(LeaseRenew command) {
            return true;
        }

        @Override
        public boolean release(ReplayId replayId, UUID runtimeInstanceId) {
            return true;
        }

        @Override
        public List<LeaseRow> findExpired(Instant now) {
            return List.of();
        }
    }
}
