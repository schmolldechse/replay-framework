package dev.voldechse.replayframework.core.recording.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.core.port.LeaseRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;
import java.util.function.IntPredicate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** A lease survives a database that is slow or away for less than its term. */
final class RecordingLeaseManagerTest {

    private static final Duration TTL = Duration.ofSeconds(30);
    private static final Duration HEARTBEAT = Duration.ofMillis(100);
    private static final Instant START = Instant.parse("2026-08-25T10:00:00Z");

    private final MutableClock clock = new MutableClock();
    private RecordingLeaseManager manager;

    @AfterEach
    void close() {
        if (manager != null) {
            manager.close();
        }
    }

    @Test
    void failedRenewalsInsideTheLeaseTermDoNotLoseTheLease() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        List<Throwable> lost = new CopyOnWriteArrayList<>();
        acquire(call -> {
            calls.incrementAndGet();
            if (call <= 3) {
                throw new IllegalStateException("database is away");
            }
            return true;
        }, lost);

        await(() -> calls.get() >= 6);

        assertTrue(lost.isEmpty(), "the lease ran for " + calls + " renewals without loss");
    }

    @Test
    void aRenewalThatNeverAnswersIsCutOffAndRepeated() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        List<Throwable> lost = new CopyOnWriteArrayList<>();
        acquire(call -> {
            calls.incrementAndGet();
            if (call == 1) {
                LockSupport.park();
            }
            return true;
        }, lost);

        await(() -> calls.get() >= 3);

        assertTrue(lost.isEmpty());
    }

    @Test
    void theLeaseIsLostOnceWhenItsConfirmedTermHasPassed() throws Exception {
        List<Throwable> lost = new CopyOnWriteArrayList<>();
        acquire(call -> {
            clock.advance(TTL.plusSeconds(1));
            throw new IllegalStateException("database is away");
        }, lost);

        await(() -> !lost.isEmpty());
        Thread.sleep(400);

        assertEquals(1, lost.size());
    }

    @Test
    void aRenewalTheDatabaseRefusesLosesTheLeaseAtOnce() throws Exception {
        List<Throwable> lost = new CopyOnWriteArrayList<>();
        acquire(call -> false, lost);

        await(() -> !lost.isEmpty());

        assertTrue(lost.getFirst() instanceof LeaseRepository.LeaseNotActiveException);
    }

    private void acquire(IntPredicate renewal, List<Throwable> lost) {
        AtomicInteger renewals = new AtomicInteger();
        LeaseRepository repository = new LeaseRepository() {
            @Override
            public LeaseRow acquire(LeaseAcquire command) {
                return new LeaseRow(
                        command.replayId(), command.runtimeInstanceId(), command.acquiredAt(),
                        command.heartbeatAt(), command.expiresAt(), 0L);
            }

            @Override
            public boolean renew(LeaseRenew command) {
                return renewal.test(renewals.incrementAndGet());
            }

            @Override
            public boolean release(ReplayId replayId, UUID runtimeInstanceId) {
                return true;
            }

            @Override
            public List<LeaseRow> findExpired(Instant now) {
                return List.of();
            }
        };
        manager = new RecordingLeaseManager(
                repository, clock, TTL, HEARTBEAT, UUID.randomUUID());
        manager.acquire(ReplayId.random(), (id, cause) -> lost.add(cause));
    }

    private static void await(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("condition was not reached");
            }
            Thread.sleep(10);
        }
    }

    private static final class MutableClock extends Clock {
        private volatile Instant now = START;

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
