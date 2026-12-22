package dev.voldechse.replayframework.core.recording.session;

import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.core.port.LeaseRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BiConsumer;

/**
 * Holds the exclusive leases of the recordings of this server and renews
 * them, each on a virtual thread of its own.
 *
 * <p>A renewal that fails is repeated until the term the database confirmed
 * last has passed; only then the lease is lost. A renewal the database refuses
 * loses it at once, because another server may hold it.</p>
 */
public final class RecordingLeaseManager implements AutoCloseable {

    private static final Duration DEFAULT_TTL = Duration.ofSeconds(30);
    private static final Duration DEFAULT_HEARTBEAT_INTERVAL = Duration.ofSeconds(10);
    private static final Duration RETRY_BASE = Duration.ofSeconds(1);

    private final LeaseRepository repository;
    private final Clock clock;
    private final Duration leaseTtl;
    private final Duration heartbeatInterval;
    private final UUID runtimeInstanceId;
    /** The leases held here. Whoever takes one out ends it, so it ends once. */
    private final ConcurrentHashMap<ReplayId, Lease> leases = new ConcurrentHashMap<>();
    private volatile boolean closed;
    private volatile BiConsumer<ReplayId, Throwable> retryObserver = (replayId, cause) -> {
    };

    /** Creates a manager with the default term and heartbeat for a new runtime instance. */
    public RecordingLeaseManager(LeaseRepository repository, Clock clock) {
        this(repository, clock, DEFAULT_TTL, DEFAULT_HEARTBEAT_INTERVAL, UUID.randomUUID());
    }

    /**
     * @param repository keeps the leases
     * @param clock dates them
     * @param leaseTtl how long a lease is valid after it was renewed
     * @param heartbeatInterval how often it is renewed; shorter than its term
     * @param runtimeInstanceId the owner of the leases
     */
    public RecordingLeaseManager(
            LeaseRepository repository,
            Clock clock,
            Duration leaseTtl,
            Duration heartbeatInterval,
            UUID runtimeInstanceId) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.leaseTtl = requirePositive(leaseTtl, "leaseTtl");
        this.heartbeatInterval = requirePositive(heartbeatInterval, "heartbeatInterval");
        if (heartbeatInterval.compareTo(leaseTtl) >= 0) {
            throw new IllegalArgumentException("heartbeatInterval must be shorter than leaseTtl");
        }
        this.runtimeInstanceId = Objects.requireNonNull(runtimeInstanceId, "runtimeInstanceId");
    }

    /** Reports every renewal that failed and is tried again. */
    public void observeRetries(BiConsumer<ReplayId, Throwable> observer) {
        this.retryObserver = Objects.requireNonNull(observer, "observer");
    }

    /** How long a lease is valid after it was renewed. */
    public Duration leaseTtl() {
        return leaseTtl;
    }

    /**
     * Acquires the lease of a recording and keeps it until it is released.
     *
     * @param lossHandler called once, on a virtual thread, when the lease is lost
     * @throws LeaseRepository.LeaseAlreadyHeldException when another server holds it
     */
    public LeaseRepository.LeaseRow acquire(ReplayId replayId, LeaseLossHandler lossHandler) {
        Lease lease = new Lease(
                Objects.requireNonNull(replayId, "replayId"), Objects.requireNonNull(lossHandler, "lossHandler"));
        if (closed) {
            throw new IllegalStateException("recording lease manager is closed");
        }
        if (leases.putIfAbsent(replayId, lease) != null) {
            throw new IllegalStateException("recording lease is already acquired locally: " + replayId);
        }
        boolean held = false;
        try {
            Instant now = clock.instant();
            LeaseRepository.LeaseRow row = repository.acquire(new LeaseRepository.LeaseAcquire(
                    replayId, runtimeInstanceId, now, now, now.plus(leaseTtl)));
            lease.keep(row.expiresAt());
            held = true;
            if (closed) {
                release(replayId);
                throw new IllegalStateException("recording lease manager is closed");
            }
            return row;
        } finally {
            if (!held) {
                leases.remove(replayId, lease);
            }
        }
    }

    /**
     * Gives a lease back.
     *
     * @return whether it was held here and the database still knew it
     */
    public boolean release(ReplayId replayId) {
        Lease lease = leases.remove(Objects.requireNonNull(replayId, "replayId"));
        if (lease == null) {
            return false;
        }
        lease.stop();
        return repository.release(replayId, runtimeInstanceId);
    }

    /** Gives every lease back. A failure does not keep the others from being released; the first is thrown. */
    public void releaseAll() {
        RuntimeException first = null;
        for (ReplayId replayId : List.copyOf(leases.keySet())) {
            try {
                release(replayId);
            } catch (RuntimeException failure) {
                if (first == null) {
                    first = failure;
                } else {
                    first.addSuppressed(failure);
                }
            }
        }
        if (first != null) {
            throw first;
        }
    }

    /** Stops renewing without giving the leases back; they run out. */
    @Override
    public void close() {
        closed = true;
        for (ReplayId replayId : List.copyOf(leases.keySet())) {
            Lease lease = leases.remove(replayId);
            if (lease != null) {
                lease.stop();
            }
        }
    }

    /** Reacts to the loss of a lease. */
    @FunctionalInterface
    public interface LeaseLossHandler {
        void onLeaseLost(ReplayId replayId, Throwable cause);
    }

    /** One lease and the thread that renews it. */
    private final class Lease {
        private final ReplayId replayId;
        private final LeaseLossHandler lossHandler;
        private volatile Thread keeper;

        private Lease(ReplayId replayId, LeaseLossHandler lossHandler) {
            this.replayId = replayId;
            this.lossHandler = lossHandler;
        }

        private void keep(Instant confirmedUntil) {
            keeper = Thread.ofVirtual().name("replay-lease-" + replayId).start(() -> renewUntilEnded(confirmedUntil));
        }

        private void stop() {
            Thread running = keeper;
            if (running != null) {
                running.interrupt();
            }
        }

        private void renewUntilEnded(Instant confirmedUntil) {
            Instant validUntil = confirmedUntil;
            Duration pause = heartbeatInterval;
            int failures = 0;
            try {
                while (true) {
                    Thread.sleep(pause);
                    if (leases.get(replayId) != this) {
                        return;
                    }
                    Instant heartbeatAt = clock.instant();
                    Instant expiresAt = heartbeatAt.plus(leaseTtl);
                    Throwable failure;
                    try {
                        if (!renew(heartbeatAt, expiresAt)) {
                            // The repository refuses a lease that expired or changed owner.
                            lose(new LeaseRepository.LeaseNotActiveException(replayId));
                            return;
                        }
                        validUntil = expiresAt;
                        pause = heartbeatInterval;
                        failures = 0;
                        continue;
                    } catch (ExecutionException failed) {
                        failure = failed.getCause();
                    } catch (TimeoutException unanswered) {
                        failure = unanswered;
                    }
                    if (!clock.instant().isBefore(validUntil)) {
                        lose(failure);
                        return;
                    }
                    pause = retryPause(failures++);
                    retryObserver.accept(replayId, failure);
                }
            } catch (InterruptedException ended) {
                // The lease was released or the manager closed.
            }
        }

        /** A database that does not answer must not hide that the lease runs out, so the wait is bounded. */
        private boolean renew(Instant heartbeatAt, Instant expiresAt)
                throws InterruptedException, ExecutionException, TimeoutException {
            FutureTask<Boolean> renewal = new FutureTask<>(() -> repository.renew(
                    new LeaseRepository.LeaseRenew(replayId, runtimeInstanceId, heartbeatAt, expiresAt)));
            Thread.ofVirtual().name("replay-lease-renewal-" + replayId).start(renewal);
            return renewal.get(heartbeatInterval.toNanos(), TimeUnit.NANOSECONDS);
        }

        private Duration retryPause(int failures) {
            Duration pause = RETRY_BASE.multipliedBy(1L << Math.min(failures, 4));
            return pause.compareTo(heartbeatInterval) < 0 ? pause : heartbeatInterval;
        }

        private void lose(Throwable cause) {
            if (leases.remove(replayId, this)) {
                lossHandler.onLeaseLost(replayId, cause);
            }
        }
    }

    private static Duration requirePositive(Duration value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException(name + " must be positive");
        }
        return value;
    }
}
