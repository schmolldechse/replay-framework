package dev.voldechse.replayframework.core.recording.session;

import dev.voldechse.replayframework.api.event.ReplayEventPublisher;
import dev.voldechse.replayframework.api.failure.ReplayFailureCode;
import dev.voldechse.replayframework.api.id.RecordingSessionId;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.core.port.ReplayRepository;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.concurrent.Future;
import java.util.function.Consumer;

/**
 * What follows a failed recording outside its session: the failure events,
 * the release of its lease and the catalog transition to FAILED. All of it
 * is best effort. The live session is already failed when it runs.
 */
final class RecordingFailures {
    private final ReplayRepository replayRepository;
    private final RecordingLeaseManager leaseManager;
    private final Executor executor;
    private final Consumer<ReplayEventPublisher.ReplayEvent> events;

    /**
     * @param executor runs what callers must not wait for
     * @param events publishes an event, it must not throw
     */
    RecordingFailures(
            ReplayRepository replayRepository,
            RecordingLeaseManager leaseManager,
            Executor executor,
            Consumer<ReplayEventPublisher.ReplayEvent> events) {
        this.replayRepository = Objects.requireNonNull(replayRepository, "replayRepository");
        this.leaseManager = Objects.requireNonNull(leaseManager, "leaseManager");
        this.executor = Objects.requireNonNull(executor, "executor");
        this.events = Objects.requireNonNull(events, "events");
    }

    /**
     * Publishes that a session changed from a status to FAILED and completed
     * with a code. A session that never began was INITIALIZING for everybody.
     */
    void publishFailure(
            DefaultRecordingSession session,
            RecordingStatus previous,
            ReplayFailureCode code) {
        events.accept(new ReplayEventPublisher.RecordingStatusChanged(
                session.id(),
                session.replayId(),
                session.begun().state() == Future.State.SUCCESS ? previous : RecordingStatus.INITIALIZING,
                RecordingStatus.FAILED,
                Instant.now()));
        events.accept(new ReplayEventPublisher.RecordingCompleted(
                session.id(),
                session.replayId(),
                RecordingStatus.FAILED,
                Optional.empty(),
                Optional.of(code),
                Instant.now()));
    }

    /**
     * Gives the lease of a failed recording back and records the failure in
     * the catalog. Blocks. A failure of either changes nothing for the caller.
     */
    void settle(ReplayId replayId, ReplayFailureCode code, String description) {
        try {
            leaseManager.release(replayId);
        } catch (RuntimeException ignored) {
            // The lease runs out by itself.
        }
        persist(replayId, code, description);
    }

    /** Like {@link #settle}, for callers that must not block, such as a connection or the server thread. */
    void settleLater(ReplayId replayId, ReplayFailureCode code, String description) {
        try {
            executor.execute(() -> settle(replayId, code, description));
        } catch (RuntimeException ignored) {
            // The session is already failed locally. A rejected diagnostic
            // callback must not re-enter CaptureRouter or throw into Netty.
        }
    }

    /**
     * Moves the catalog row to FAILED from any unfinished state. Blocks. The session is failed
     * whether this succeeds or not, so a database that is away is not reported again.
     */
    private void persist(ReplayId replayId, ReplayFailureCode code, String description) {
        try {
            Optional<RecordingStatus> current =
                    replayRepository.find(replayId).map(ReplayRepository.ReplayRow::status);
            if (current.filter(RecordingFailures::unfinished).isPresent()) {
                replayRepository.transition(failedTransition(replayId, current.get(), code, description));
            }
        } catch (RuntimeException ignored) {
            // Also when another path finished the row meanwhile.
        }
    }

    private static boolean unfinished(RecordingStatus status) {
        return status == RecordingStatus.INITIALIZING
                || status == RecordingStatus.RECORDING
                || status == RecordingStatus.FINALIZING;
    }

    private static ReplayRepository.ReplayTransition failedTransition(
            ReplayId replayId,
            RecordingStatus from,
            ReplayFailureCode code,
            String description) {
        return new ReplayRepository.ReplayTransition(
                replayId,
                from,
                RecordingStatus.FAILED,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.of(new ReplayRepository.FailureDetails(code, description, Instant.now())),
                Optional.empty());
    }

    /**
     * The catalog diagnostic of a failure.
     *
     * @param sessionId the session, or {@code null} before it exists
     */
    static String describe(
            ReplayId replayId,
            RecordingSessionId sessionId,
            String stage,
            Throwable cause) {
        StringBuilder value = new StringBuilder("recording ").append(stage)
                .append(" failed; replay=").append(replayId);
        if (sessionId != null) {
            value.append(", session=").append(sessionId);
        }
        // Only the exception class is persisted. Raw messages may contain
        // payload fragments, credentials or remote URLs and are not safe DB
        // diagnostics.
        value.append(", cause=").append(cause.getClass().getSimpleName());
        return value.toString();
    }
}
