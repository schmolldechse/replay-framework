package dev.voldechse.replayframework.core.recording.recovery;

import dev.voldechse.replayframework.api.failure.ReplayFailureCode;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.api.replay.ReplayStateException;
import dev.voldechse.replayframework.core.artifact.ReplayArtifactReader;
import dev.voldechse.replayframework.core.port.LeaseRepository;
import dev.voldechse.replayframework.core.port.ReplayRepository;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * Resolves expired recording leases during runtime startup.
 *
 * <p>Recovery is deliberately conservative: a published manifest is recorded
 * as diagnostic evidence, but an expired active lease is never promoted to an
 * available replay because the recording process may have stopped before its
 * final database commit.</p>
 */
public final class RecordingRecoveryService {

    private final LeaseRepository leaseRepository;
    private final ReplayRepository replayRepository;
    private final ReplayArtifactReader artifactReader;
    private final Clock clock;
    private final Duration finalizingGrace;
    private final Predicate<ReplayId> sealedHere;

    /**
     * @param leaseRepository the leases, of every server
     * @param replayRepository the replay catalog
     * @param artifactReader reports whether a manifest was already published
     * @param clock dates the failures
     * @param finalizingGrace how long a sealed recording waits for the server that owns its workspace
     * @param sealedHere whether a sealed workspace of the recording lies on this server
     */
    public RecordingRecoveryService(
            LeaseRepository leaseRepository,
            ReplayRepository replayRepository,
            ReplayArtifactReader artifactReader,
            Clock clock,
            Duration finalizingGrace,
            Predicate<ReplayId> sealedHere) {
        this.sealedHere = Objects.requireNonNull(sealedHere, "sealedHere");
        this.finalizingGrace = Objects.requireNonNull(finalizingGrace, "finalizingGrace");
        this.leaseRepository = Objects.requireNonNull(leaseRepository, "leaseRepository");
        this.replayRepository = Objects.requireNonNull(replayRepository, "replayRepository");
        this.artifactReader = Objects.requireNonNull(artifactReader, "artifactReader");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Fails the recordings whose lease expired and gives those leases back.
     * Blocks. One run at a time; a recording that cannot be judged now is
     * left for the next run.
     *
     * @param now the time that decides which leases are expired
     */
    public synchronized RecoveryReport recoverExpired(Instant now) {
        List<LeaseRepository.LeaseRow> expired = leaseRepository.findExpired(Objects.requireNonNull(now, "now"));
        RecoveryCounters counters = new RecoveryCounters(expired.size(), now);
        for (LeaseRepository.LeaseRow lease : expired) {
            try {
                recover(lease, counters);
            } catch (RuntimeException unavailable) {
                // The lease stays and the next run looks at it again.
            }
        }
        return counters.report();
    }

    private void recover(LeaseRepository.LeaseRow lease, RecoveryCounters counters) {
        Optional<ReplayRepository.ReplayRow> row = replayRepository.find(lease.replayId());
        if (row.isEmpty()) {
            release(lease);
            return;
        }
        switch (row.get().status()) {
            case AVAILABLE, FAILED, DELETING -> {
                counters.alreadyTerminal++;
                release(lease);
                return;
            }
            case RECORDING, FINALIZING -> {
                // A recording sealed in a workspace of this server is complete:
                // the publication owns it, whatever its lease and status say.
                if (sealedHere.test(lease.replayId())) {
                    return;
                }
            }
            case INITIALIZING -> {
                // Nothing of it was recorded.
            }
        }
        if (row.get().status() == RecordingStatus.FINALIZING
                && lease.expiresAt().isAfter(counters.now.minus(finalizingGrace))) {
            // The sealed recording is published again by the server that owns
            // its workspace. Its lease row stays: it dates how long the publication has waited.
            return;
        }
        if (isPublished(row.get())) {
            counters.publishedManifestDiagnostics++;
        }
        if (fail(row.get())) {
            counters.failed.add(lease.replayId());
        }
        release(lease);
    }

    private boolean isPublished(ReplayRepository.ReplayRow replay) {
        try {
            return artifactReader.isPublished(replay);
        } catch (IOException | RuntimeException unavailable) {
            // Only reported, so it does not keep the recording from being failed.
            return false;
        }
    }

    /** Whether the recording is failed now, by this run or by another path. */
    private boolean fail(ReplayRepository.ReplayRow replay) {
        try {
            replayRepository.transition(new ReplayRepository.ReplayTransition(
                    replay.replayId(),
                    replay.status(),
                    RecordingStatus.FAILED,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.of(new ReplayRepository.FailureDetails(
                            ReplayFailureCode.SERVER_CRASH,
                            "recording recovery found an expired lease; replay=" + replay.replayId(),
                            clock.instant())),
                    Optional.empty()));
            return true;
        } catch (ReplayStateException conflict) {
            return true;
        }
    }

    private void release(LeaseRepository.LeaseRow lease) {
        leaseRepository.release(lease.replayId(), lease.runtimeInstanceId());
    }

    /** Immutable summary of one startup recovery pass. */
    public record RecoveryReport(
            int expiredLeases,
            int failedRecordings,
            int alreadyTerminal,
            int publishedManifestDiagnostics,
            List<ReplayId> failed) {
        public RecoveryReport {
            if (expiredLeases < 0 || failedRecordings < 0 || alreadyTerminal < 0
                    || publishedManifestDiagnostics < 0) {
                throw new IllegalArgumentException("recovery counters must not be negative");
            }
            failed = List.copyOf(Objects.requireNonNull(failed, "failed"));
        }
    }

    private static final class RecoveryCounters {
        private final Instant now;
        private final int expiredLeases;
        private int alreadyTerminal;
        private int publishedManifestDiagnostics;
        private final List<ReplayId> failed = new ArrayList<>();

        private RecoveryCounters(int expiredLeases, Instant now) {
            this.now = now;
            this.expiredLeases = expiredLeases;
        }

        private RecoveryReport report() {
            return new RecoveryReport(
                    expiredLeases,
                    failed.size(),
                    alreadyTerminal,
                    publishedManifestDiagnostics,
                    failed);
        }
    }
}
