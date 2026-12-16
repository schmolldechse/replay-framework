package dev.voldechse.replayframework.core.recording;

import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.core.port.LeaseRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

/**
 * Periodic recording recovery and workspace retention.
 *
 * <p>The startup pass runs recovery before new recordings are accepted; the
 * periodic pass repeats it so a fast restart cannot miss an expired lease.
 * Workspace cleanup deletes published and deleted workspaces immediately,
 * failed workspaces after {@code keepFailedWork}, and orphan directories
 * after a grace period.</p>
 */
public final class RecordingMaintenance implements AutoCloseable {
    private static final System.Logger LOGGER =
            System.getLogger(RecordingMaintenance.class.getName());

    private final Function<Instant, CompletionStage<RecordingRecoveryService.RecoveryReport>> recovery;
    private final RecordingWorkspaces workspaces;
    private final RecordingResumption resumption;
    private final Function<ReplayId, CompletionStage<Optional<RecordingStatus>>> statusLookup;
    private final Clock clock;
    private final ScheduledExecutorService scheduler;
    private final Executor executor;
    private final Duration recoveryInterval;
    private final Duration cleanupInterval;
    private final Duration keepFailedWork;
    private final Duration orphanGrace;
    private final AtomicBoolean started = new AtomicBoolean();
    private final AtomicBoolean closed = new AtomicBoolean();
    private final AtomicBoolean cleanupRunning = new AtomicBoolean();
    private volatile ScheduledFuture<?> recoveryTask;
    private volatile ScheduledFuture<?> cleanupTask;

    public RecordingMaintenance(
            Function<Instant, CompletionStage<RecordingRecoveryService.RecoveryReport>> recovery,
            RecordingWorkspaces workspaces,
            RecordingResumption resumption,
            Function<ReplayId, CompletionStage<Optional<RecordingStatus>>> statusLookup,
            Clock clock,
            ScheduledExecutorService scheduler,
            Executor executor,
            Duration recoveryInterval,
            Duration cleanupInterval,
            Duration keepFailedWork,
            Duration orphanGrace) {
        this.recovery = Objects.requireNonNull(recovery, "recovery");
        this.workspaces = Objects.requireNonNull(workspaces, "workspaces");
        this.resumption = Objects.requireNonNull(resumption, "resumption");
        this.statusLookup = Objects.requireNonNull(statusLookup, "statusLookup");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.executor = Objects.requireNonNull(executor, "executor");
        this.recoveryInterval = requirePositive(recoveryInterval, "recoveryInterval");
        this.cleanupInterval = requirePositive(cleanupInterval, "cleanupInterval");
        this.keepFailedWork = requirePositive(keepFailedWork, "keepFailedWork");
        this.orphanGrace = requirePositive(orphanGrace, "orphanGrace");
    }

    /** Runs one startup pass: publication resumption, lease recovery, then workspace cleanup. */
    public CompletionStage<RecordingRecoveryService.RecoveryReport> recoverNow() {
        return resumeAndRecover().thenCompose(report -> cleanup().thenApply(cleanup -> {
            logCleanup(cleanup);
            return report;
        }));
    }

    private CompletionStage<RecordingRecoveryService.RecoveryReport> resumeAndRecover() {
        return resumePublications()
                .thenCompose(ignored -> Objects.requireNonNull(
                        recovery.apply(clock.instant()), "recovery result"))
                .thenApply(report -> {
                    logRecovery(report);
                    return report;
                });
    }

    /**
     * Continues the publication of every sealed recording that nobody is
     * publishing. It runs before every recovery pass: after a fast restart the
     * lease of the previous process is still held, and a later pass takes it
     * over once it has expired.
     */
    private CompletionStage<Void> resumePublications() {
        return CompletableFuture.supplyAsync(workspaces::list, executor).thenCompose(ids -> {
            CompletionStage<Void> chain = CompletableFuture.completedFuture(null);
            for (ReplayId id : ids) {
                chain = chain.thenCompose(ignored -> {
                    try {
                        return resumption.resume(id, workspaces.path(id))
                                .handle((started, failure) -> {
                                    if (failure != null && isLeaseHeld(failure)) {
                                        LOGGER.log(System.Logger.Level.DEBUG,
                                                "lease of " + id + " is still held, trying again later");
                                    } else if (failure != null) {
                                        LOGGER.log(System.Logger.Level.WARNING,
                                                "could not continue the publication of " + id, failure);
                                    } else if (Boolean.TRUE.equals(started)) {
                                        LOGGER.log(System.Logger.Level.INFO,
                                                "Continuing the publication of recording " + id);
                                    }
                                    return (Void) null;
                                });
                    } catch (Throwable failure) {
                        LOGGER.log(System.Logger.Level.WARNING,
                                "could not continue the publication of " + id, failure);
                        return CompletableFuture.<Void>completedFuture(null);
                    }
                });
            }
            return chain;
        });
    }

    private static boolean isLeaseHeld(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof LeaseRepository.LeaseAlreadyHeldException) {
                return true;
            }
        }
        return false;
    }

    /** Starts the periodic recovery and cleanup passes once. */
    public void startPeriodic() {
        if (closed.get() || !started.compareAndSet(false, true)) {
            return;
        }
        try {
            recoveryTask = scheduler.scheduleWithFixedDelay(
                    this::runRecovery,
                    recoveryInterval.toNanos(),
                    recoveryInterval.toNanos(),
                    TimeUnit.NANOSECONDS);
            cleanupTask = scheduler.scheduleWithFixedDelay(
                    this::runCleanup,
                    cleanupInterval.toNanos(),
                    cleanupInterval.toNanos(),
                    TimeUnit.NANOSECONDS);
        } catch (RuntimeException failure) {
            LOGGER.log(System.Logger.Level.WARNING,
                    "could not schedule recording maintenance", failure);
        }
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        ScheduledFuture<?> recovery = recoveryTask;
        if (recovery != null) {
            recovery.cancel(false);
        }
        ScheduledFuture<?> cleanup = cleanupTask;
        if (cleanup != null) {
            cleanup.cancel(false);
        }
    }

    private void runRecovery() {
        try {
            resumeAndRecover().whenComplete((report, failure) -> {
                if (failure != null) {
                    LOGGER.log(System.Logger.Level.WARNING,
                            "periodic recording recovery failed", failure);
                }
            });
        } catch (Throwable failure) {
            LOGGER.log(System.Logger.Level.WARNING,
                    "periodic recording recovery failed", failure);
        }
    }

    private void runCleanup() {
        if (!cleanupRunning.compareAndSet(false, true)) {
            return;
        }
        try {
            cleanup().whenComplete((report, failure) -> {
                cleanupRunning.set(false);
                if (failure != null) {
                    LOGGER.log(System.Logger.Level.WARNING,
                            "periodic recording workspace cleanup failed", failure);
                } else {
                    logCleanup(report);
                }
            });
        } catch (Throwable failure) {
            cleanupRunning.set(false);
            LOGGER.log(System.Logger.Level.WARNING,
                    "periodic recording workspace cleanup failed", failure);
        }
    }

    private CompletionStage<CleanupReport> cleanup() {
        Instant now = clock.instant();
        return CompletableFuture.supplyAsync(workspaces::list, executor)
                .thenCompose(ids -> cleanupNext(ids, 0, new CleanupCounters(now)));
    }

    private CompletionStage<CleanupReport> cleanupNext(
            List<ReplayId> ids,
            int index,
            CleanupCounters counters) {
        if (index >= ids.size()) {
            return CompletableFuture.completedFuture(counters.report());
        }
        ReplayId id = ids.get(index);
        final CompletionStage<Optional<RecordingStatus>> statusStage;
        try {
            statusStage = Objects.requireNonNull(
                    statusLookup.apply(id), "status lookup result");
        } catch (Throwable failure) {
            counters.lookupFailures++;
            return cleanupNext(ids, index + 1, counters);
        }
        return statusStage
                .handle((status, failure) -> new StatusLookup(status, failure))
                .thenCompose(lookup -> decide(id, lookup, counters))
                .thenCompose(ignored -> cleanupNext(ids, index + 1, counters));
    }

    private CompletionStage<Void> decide(
            ReplayId id,
            StatusLookup lookup,
            CleanupCounters counters) {
        if (lookup.failure() != null || lookup.status() == null) {
            counters.lookupFailures++;
            return CompletableFuture.completedFuture(null);
        }
        if (lookup.status().isEmpty()) {
            return lastModified(id).thenCompose(modified -> {
                if (modified.isPresent()
                        && modified.get().isBefore(counters.now.minus(orphanGrace))) {
                    return delete(id, counters, Kind.ORPHAN);
                }
                return CompletableFuture.completedFuture(null);
            });
        }
        RecordingStatus status = lookup.status().get();
        if (status == RecordingStatus.AVAILABLE) {
            return delete(id, counters, Kind.AVAILABLE);
        }
        if (status == RecordingStatus.DELETING) {
            return delete(id, counters, Kind.FAILED);
        }
        if (status == RecordingStatus.FAILED) {
            return lastModified(id).thenCompose(modified -> {
                if (modified.isPresent()
                        && modified.get().isBefore(counters.now.minus(keepFailedWork))) {
                    return delete(id, counters, Kind.FAILED);
                }
                counters.retainedFailed++;
                return CompletableFuture.completedFuture(null);
            });
        }
        counters.keptActive++;
        return CompletableFuture.completedFuture(null);
    }

    private CompletionStage<Optional<Instant>> lastModified(ReplayId id) {
        return CompletableFuture.supplyAsync(() -> workspaces.lastModified(id), executor);
    }

    private CompletionStage<Void> delete(
            ReplayId id,
            CleanupCounters counters,
            Kind kind) {
        return CompletableFuture.runAsync(() -> workspaces.delete(id), executor)
                .handle((ignored, failure) -> {
                    if (failure != null) {
                        counters.deleteFailures++;
                    } else {
                        counters.deleted(kind, id);
                    }
                    return null;
                });
    }

    private static void logRecovery(RecordingRecoveryService.RecoveryReport report) {
        LOGGER.log(System.Logger.Level.INFO,
                "Recording recovery: expired={0}, failed={1}, alreadyTerminal={2}, "
                        + "publishedManifests={3}, failedReplays={4}",
                report.expiredLeases(),
                report.failedRecordings(),
                report.alreadyTerminal(),
                report.publishedManifestDiagnostics(),
                report.failed());
    }

    private static void logCleanup(CleanupReport report) {
        LOGGER.log(System.Logger.Level.INFO,
                "Recording workspace cleanup: available={0}, failed={1}, orphans={2}, "
                        + "active={3}, retained={4}, lookupFailures={5}, deleteFailures={6}, "
                        + "deleted={7}",
                report.deletedAvailable(),
                report.deletedFailed(),
                report.deletedOrphans(),
                report.keptActive(),
                report.retainedFailed(),
                report.lookupFailures(),
                report.deleteFailures(),
                report.deleted());
    }

    private static Duration requirePositive(Duration value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException(name + " must be positive");
        }
        return value;
    }

    private record StatusLookup(
            Optional<RecordingStatus> status,
            Throwable failure) {
    }

    private enum Kind {
        AVAILABLE,
        FAILED,
        ORPHAN
    }

    private static final class CleanupCounters {
        private final Instant now;
        private final List<ReplayId> deleted = new ArrayList<>();
        private int deletedAvailable;
        private int deletedFailed;
        private int deletedOrphans;
        private int keptActive;
        private int retainedFailed;
        private int lookupFailures;
        private int deleteFailures;

        private CleanupCounters(Instant now) {
            this.now = now;
        }

        private void deleted(Kind kind, ReplayId id) {
            switch (kind) {
                case AVAILABLE -> deletedAvailable++;
                case FAILED -> deletedFailed++;
                case ORPHAN -> deletedOrphans++;
            }
            deleted.add(id);
        }

        private CleanupReport report() {
            return new CleanupReport(
                    deletedAvailable,
                    deletedFailed,
                    deletedOrphans,
                    keptActive,
                    retainedFailed,
                    lookupFailures,
                    deleteFailures,
                    deleted);
        }
    }

    /** Immutable summary of one workspace cleanup pass. */
    public record CleanupReport(
            int deletedAvailable,
            int deletedFailed,
            int deletedOrphans,
            int keptActive,
            int retainedFailed,
            int lookupFailures,
            int deleteFailures,
            List<ReplayId> deleted) {
        public CleanupReport {
            if (deletedAvailable < 0 || deletedFailed < 0 || deletedOrphans < 0
                    || keptActive < 0 || retainedFailed < 0 || lookupFailures < 0
                    || deleteFailures < 0) {
                throw new IllegalArgumentException("cleanup counters must not be negative");
            }
            deleted = List.copyOf(Objects.requireNonNull(deleted, "deleted"));
        }
    }
}
