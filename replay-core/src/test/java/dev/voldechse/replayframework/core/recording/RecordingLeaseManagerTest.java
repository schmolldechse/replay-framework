package dev.voldechse.replayframework.core.recording;

import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.core.port.LeaseRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.IntFunction;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A lease survives a database that is slow or away for less than its term. */
final class RecordingLeaseManagerTest {

    private static final Duration TTL = Duration.ofSeconds(30);
    private static final Duration HEARTBEAT = Duration.ofMillis(100);
    private static final Instant START = Instant.parse("2026-08-25T10:00:00Z");

    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
    private final MutableClock clock = new MutableClock();
    private RecordingLeaseManager manager;

    @AfterEach
    void close() {
        if (manager != null) {
            manager.close();
        }
        scheduler.shutdownNow();
    }

    @Test
    void failedRenewalsInsideTheLeaseTermDoNotLoseTheLease() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        List<Throwable> lost = new CopyOnWriteArrayList<>();
        acquire(call -> {
            calls.incrementAndGet();
            return call <= 3
                    ? CompletableFuture.failedFuture(new IllegalStateException("database is away"))
                    : CompletableFuture.completedFuture(true);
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
            return call == 1 ? new CompletableFuture<>() : CompletableFuture.completedFuture(true);
        }, lost);

        await(() -> calls.get() >= 3);

        assertTrue(lost.isEmpty());
    }

    @Test
    void theLeaseIsLostOnceWhenItsConfirmedTermHasPassed() throws Exception {
        List<Throwable> lost = new CopyOnWriteArrayList<>();
        acquire(call -> {
            clock.advance(TTL.plusSeconds(1));
            return CompletableFuture.failedFuture(new IllegalStateException("database is away"));
        }, lost);

        await(() -> !lost.isEmpty());
        Thread.sleep(400);

        assertEquals(1, lost.size());
    }

    @Test
    void aRenewalTheDatabaseRefusesLosesTheLeaseAtOnce() throws Exception {
        List<Throwable> lost = new CopyOnWriteArrayList<>();
        acquire(call -> CompletableFuture.completedFuture(false), lost);

        await(() -> !lost.isEmpty());

        assertTrue(lost.getFirst() instanceof LeaseRepository.LeaseNotActiveException);
    }

    private void acquire(IntFunction<CompletionStage<Boolean>> renewal, List<Throwable> lost) {
        AtomicInteger renewals = new AtomicInteger();
        LeaseRepository repository = new LeaseRepository() {
            @Override
            public CompletionStage<LeaseRow> acquire(LeaseAcquire command) {
                return CompletableFuture.completedFuture(new LeaseRow(
                        command.replayId(), command.runtimeInstanceId(), command.acquiredAt(),
                        command.heartbeatAt(), command.expiresAt(), 0L));
            }

            @Override
            public CompletionStage<Boolean> renew(LeaseRenew command) {
                return renewal.apply(renewals.incrementAndGet());
            }

            @Override
            public CompletionStage<Boolean> release(ReplayId replayId, UUID runtimeInstanceId) {
                return CompletableFuture.completedFuture(true);
            }

            @Override
            public CompletionStage<List<LeaseRow>> findExpired(Instant now) {
                return CompletableFuture.completedFuture(List.of());
            }
        };
        manager = new RecordingLeaseManager(
                repository, clock, TTL, HEARTBEAT, scheduler, Runnable::run, UUID.randomUUID());
        manager.acquire(ReplayId.random(), (id, cause) -> lost.add(cause)).toCompletableFuture().join();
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
