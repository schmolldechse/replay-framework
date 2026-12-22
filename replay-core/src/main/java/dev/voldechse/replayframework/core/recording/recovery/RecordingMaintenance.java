package dev.voldechse.replayframework.core.recording.recovery;

import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.core.async.Periodic;
import dev.voldechse.replayframework.core.port.LeaseRepository;
import dev.voldechse.replayframework.core.recording.publication.RecordingResumption;
import dev.voldechse.replayframework.core.recording.publication.RecordingWorkspaces;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * Periodic recording recovery and workspace retention.
 *
 * <p>The startup pass runs recovery before new recordings are accepted; the
 * periodic pass repeats it so a fast restart cannot miss an expired lease.
 * Workspace cleanup deletes published workspaces immediately and failed ones
 * after {@code keepFailedWork}. The workspace of a deleted replay goes with
 * everything else that is kept of it, see
 * {@link dev.voldechse.replayframework.core.replay.removal.LocalReplays}.</p>
 */
public final class RecordingMaintenance implements AutoCloseable {
    private static final System.Logger LOGGER =
            System.getLogger(RecordingMaintenance.class.getName());

    private final Function<Instant, RecordingRecoveryService.RecoveryReport> recovery;
    private final RecordingWorkspaces workspaces;
    private final RecordingResumption resumption;
    private final Function<ReplayId, Optional<RecordingStatus>> statusLookup;
    private final Clock clock;
    private final Duration recoveryInterval;
    private final Duration cleanupInterval;
    private final Duration keepFailedWork;
    private final Periodic periodic = new Periodic();

    /**
     * @param recovery fails recordings whose lease expired
     * @param workspaces the recording workspaces of this server
     * @param resumption continues sealed recordings
     * @param statusLookup the catalog status of a replay; empty when the catalog does not know it
     * @param clock dates workspaces
     * @param recoveryInterval how often expired leases are looked for
     * @param cleanupInterval how often workspaces are cleaned up
     * @param keepFailedWork how long the workspace of a failed recording is kept
     */
    public RecordingMaintenance(
            Function<Instant, RecordingRecoveryService.RecoveryReport> recovery,
            RecordingWorkspaces workspaces,
            RecordingResumption resumption,
            Function<ReplayId, Optional<RecordingStatus>> statusLookup,
            Clock clock,
            Duration recoveryInterval,
            Duration cleanupInterval,
            Duration keepFailedWork) {
        this.recovery = Objects.requireNonNull(recovery, "recovery");
        this.workspaces = Objects.requireNonNull(workspaces, "workspaces");
        this.resumption = Objects.requireNonNull(resumption, "resumption");
        this.statusLookup = Objects.requireNonNull(statusLookup, "statusLookup");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.recoveryInterval = requirePositive(recoveryInterval, "recoveryInterval");
        this.cleanupInterval = requirePositive(cleanupInterval, "cleanupInterval");
        this.keepFailedWork = requirePositive(keepFailedWork, "keepFailedWork");
    }

    /**
     * Continues sealed recordings, fails those whose lease expired and cleans
     * the workspaces up, once. Blocks; the server start waits for it.
     */
    public RecordingRecoveryService.RecoveryReport recoverNow() {
        RecordingRecoveryService.RecoveryReport report = resumeAndRecover();
        logCleanup(cleanUp());
        return report;
    }

    private RecordingRecoveryService.RecoveryReport resumeAndRecover() {
        workspaces.replays().forEach(this::resume);
        RecordingRecoveryService.RecoveryReport report = recovery.apply(clock.instant());
        logRecovery(report);
        return report;
    }

    private void resume(ReplayId id) {
        try {
            if (resumption.resume(id, workspaces.path(id))) {
                LOGGER.log(System.Logger.Level.INFO, "Continuing the publication of recording " + id);
            }
        } catch (LeaseRepository.LeaseAlreadyHeldException held) {
            LOGGER.log(System.Logger.Level.DEBUG, "lease of " + id + " is still held, trying again later");
        } catch (RuntimeException failure) {
            LOGGER.log(System.Logger.Level.WARNING, "could not continue the publication of " + id, failure);
        }
    }

    /** Repeats recovery and cleanup in the background until {@link #close()}. */
    public void startPeriodic() {
        periodic.every("recording recovery", recoveryInterval, recoveryInterval, this::resumeAndRecover);
        periodic.every("workspace cleanup", cleanupInterval, cleanupInterval, () -> logCleanup(cleanUp()));
    }

    /** Ends the periodic runs. */
    @Override
    public void close() {
        periodic.close();
    }

    private CleanupReport cleanUp() {
        CleanupCounters counters = new CleanupCounters(clock.instant());
        for (ReplayId id : workspaces.replays()) {
            Optional<RecordingStatus> status;
            try {
                status = statusLookup.apply(id);
            } catch (RuntimeException unavailable) {
                counters.lookupFailures++;
                continue;
            }
            cleanUp(id, status, counters);
        }
        return counters.report();
    }

    private void cleanUp(ReplayId id, Optional<RecordingStatus> status, CleanupCounters counters) {
        if (status.isEmpty()) {
            return;
        }
        switch (status.get()) {
            case AVAILABLE -> delete(id, counters, Kind.AVAILABLE);
            case FAILED -> {
                if (untouchedFor(id, keepFailedWork, counters)) {
                    delete(id, counters, Kind.FAILED);
                } else {
                    counters.retainedFailed++;
                }
            }
            case INITIALIZING, RECORDING, FINALIZING -> counters.keptActive++;
            case DELETING -> {
                // Goes with everything else that is kept of the replay.
            }
        }
    }

    private boolean untouchedFor(ReplayId id, Duration duration, CleanupCounters counters) {
        return workspaces.lastModified(id)
                .filter(modified -> modified.isBefore(counters.now.minus(duration)))
                .isPresent();
    }

    private void delete(ReplayId id, CleanupCounters counters, Kind kind) {
        try {
            workspaces.drop(id);
            counters.deleted(kind, id);
        } catch (RuntimeException failure) {
            counters.deleteFailures++;
        }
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
                "Recording workspace cleanup: available={0}, failed={1}, "
                        + "active={2}, retained={3}, lookupFailures={4}, deleteFailures={5}, "
                        + "deleted={6}",
                report.deletedAvailable(),
                report.deletedFailed(),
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

    private enum Kind {
        AVAILABLE,
        FAILED
    }

    private static final class CleanupCounters {
        private final Instant now;
        private final List<ReplayId> deleted = new ArrayList<>();
        private int deletedAvailable;
        private int deletedFailed;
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
            }
            deleted.add(id);
        }

        private CleanupReport report() {
            return new CleanupReport(
                    deletedAvailable,
                    deletedFailed,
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
            int keptActive,
            int retainedFailed,
            int lookupFailures,
            int deleteFailures,
            List<ReplayId> deleted) {
        public CleanupReport {
            if (deletedAvailable < 0 || deletedFailed < 0
                    || keptActive < 0 || retainedFailed < 0 || lookupFailures < 0
                    || deleteFailures < 0) {
                throw new IllegalArgumentException("cleanup counters must not be negative");
            }
            deleted = List.copyOf(Objects.requireNonNull(deleted, "deleted"));
        }
    }
}
