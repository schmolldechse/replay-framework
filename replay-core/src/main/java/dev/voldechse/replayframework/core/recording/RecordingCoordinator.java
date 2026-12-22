package dev.voldechse.replayframework.core.recording;

import dev.voldechse.replayframework.api.failure.FeatureUnavailableException;
import dev.voldechse.replayframework.api.recording.RecordingFailedException;
import dev.voldechse.replayframework.adapter.ReplayAdapter;
import dev.voldechse.replayframework.api.event.ReplayEventPublisher;
import dev.voldechse.replayframework.api.id.RecordingSessionId;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.recording.RecordingRequest;
import dev.voldechse.replayframework.api.recording.RecordingSession;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.api.recording.ReplayCompletionReason;
import dev.voldechse.replayframework.api.failure.ReplayFailureCode;
import dev.voldechse.replayframework.api.replay.ReplayStorageBackend;
import dev.voldechse.replayframework.core.async.Background;
import dev.voldechse.replayframework.core.capture.CaptureRouter;
import dev.voldechse.replayframework.core.diagnostics.ReplayDiagnostics;
import dev.voldechse.replayframework.core.diagnostics.ServerProbe;
import dev.voldechse.replayframework.core.port.ReplayRepository;
import java.io.IOException;
import java.time.Instant;
import java.nio.file.Path;
import java.util.Map;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Owns the active recordings: their registry, the lifecycle of the
 * coordinator, finalization and the failures that end a recording.
 *
 * <p>A start runs as a {@link RecordingInitialization}; the scene watches
 * are kept by {@link SceneWatches} and what follows a failure outside the
 * session by {@link RecordingFailures}. A session is registered while it is
 * still INITIALIZING, where it rejects packets until the catalog transition
 * to RECORDING succeeds.</p>
 *
 * <p>What may be called from the server thread or a connection returns at
 * once; the methods that say so block and run on virtual threads.</p>
 */
public final class RecordingCoordinator {
    private static final System.Logger LOGGER =
            System.getLogger(RecordingCoordinator.class.getName());

    private final CaptureRouter captureRouter;
    private final FinalizationHandler finalizationHandler;
    private final Consumer<ReplayEventPublisher.ReplayEvent> eventSink;
    private final ReplayDiagnostics diagnostics;
    private final SceneWatches sceneWatches;
    private final RecordingFailures failures;
    private final RecordingInitialization.Services initializationServices;
    private final Executor executor;
    private final Map<RecordingSessionId, DefaultRecordingSession> sessions =
            new ConcurrentHashMap<>();
    private final Object lifecycleLock = new Object();
    private final AtomicBoolean closed = new AtomicBoolean();
    private final AtomicBoolean adapterFailed = new AtomicBoolean();

    RecordingCoordinator(
            ReplayAdapter adapter,
            CaptureRouter captureRouter,
            ReplayRepository replayRepository,
            ScopeResolver scopeResolver,
            RecordingTarget recordingTarget,
            FinalizationHandler finalizationHandler,
            RecordingLeaseManager leaseManager,
            Executor executor,
            Consumer<ReplayEventPublisher.ReplayEvent> eventSink,
            ReplayDiagnostics diagnostics,
            WorldDimensions worldDimensions) {
        this(adapter, captureRouter, replayRepository, scopeResolver, recordingTarget,
                finalizationHandler, leaseManager, executor, eventSink, diagnostics,
                ServerProbe.NONE, worldDimensions);
    }

    RecordingCoordinator(
            ReplayAdapter adapter,
            CaptureRouter captureRouter,
            ReplayRepository replayRepository,
            ScopeResolver scopeResolver,
            RecordingTarget recordingTarget,
            FinalizationHandler finalizationHandler,
            RecordingLeaseManager leaseManager,
            Executor executor,
            Consumer<ReplayEventPublisher.ReplayEvent> eventSink,
            ReplayDiagnostics diagnostics,
            ServerProbe serverProbe,
            WorldDimensions worldDimensions) {
        this.captureRouter = Objects.requireNonNull(captureRouter, "captureRouter");
        this.finalizationHandler = Objects.requireNonNull(finalizationHandler, "finalizationHandler");
        this.eventSink = Objects.requireNonNull(eventSink, "eventSink");
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
        this.executor = Objects.requireNonNull(executor, "executor");
        this.sceneWatches = new SceneWatches(adapter);
        this.failures = new RecordingFailures(
                replayRepository, leaseManager, executor, this::publishEvent);
        this.initializationServices = new RecordingInitialization.Services(
                adapter,
                replayRepository,
                scopeResolver,
                recordingTarget,
                leaseManager,
                failures,
                sceneWatches,
                serverProbe,
                worldDimensions);
    }

    /** Starts one isolated recording without blocking the caller. */
    CompletionStage<DefaultRecordingSession> start(RecordingRequest request) {
        Objects.requireNonNull(request, "request");
        synchronized (lifecycleLock) {
            if (closed.get()) {
                return CompletableFuture.failedFuture(
                        new FeatureUnavailableException("recording is shut down"));
            }
        }
        return Background.supply(executor, new RecordingInitialization(
                this, initializationServices, request, RecordingSessionId.random(), ReplayId.random())::run);
    }

    Optional<DefaultRecordingSession> active(RecordingSessionId id) {
        Objects.requireNonNull(id, "id");
        return Optional.ofNullable(sessions.get(id));
    }

    /** Updates internal diagnostics without exposing the collector publicly. */
    void sessionUpdated(DefaultRecordingSession session) {
        try {
            diagnostics.recordingUpdated(session, session.queue().queuedBytes());
        } catch (RuntimeException ignored) {
            // Diagnostics are passive and cannot affect capture or finalization.
        }
    }

    /** Records one successfully admitted packet. */
    void packetCaptured() {
        try {
            diagnostics.packetCaptured(1L);
        } catch (RuntimeException ignored) {
            // Diagnostics are passive and cannot affect capture or finalization.
        }
    }

    /** Converts a global capture-bridge failure into failures for active sessions. */
    void onAdapterFailure(Throwable failure) {
        Objects.requireNonNull(failure, "failure");
        adapterFailed.set(true);
        // The catalog only stores the exception class; the console is the one
        // place where the full cause of a capture-integrity failure is visible.
        LOGGER.log(System.Logger.Level.ERROR,
                "Replay capture adapter failed; active recordings fail and new ones are rejected",
                failure);
        for (DefaultRecordingSession session : sessions.values()) {
            failSession(session, session.status(), ReplayFailureCode.ADAPTER_ERROR,
                    "adapter capture failure", failure);
        }
    }

    /** Isolates one failing sink from all overlapping sessions. */
    void onSinkFailure(RecordingSessionId sessionId, Throwable failure) {
        DefaultRecordingSession session = sessions.get(Objects.requireNonNull(sessionId, "sessionId"));
        if (session == null) {
            return;
        }
        Objects.requireNonNull(failure, "failure");
        ReplayFailureCode code = isQueueOverflow(failure)
                ? ReplayFailureCode.QUEUE_OVERFLOW
                : ReplayFailureCode.INTERNAL_ERROR;
        failSession(session, RecordingStatus.RECORDING, code, "recording sink failure", failure);
    }

    /** A running recording kept a new marker. */
    void onMarked(DefaultRecordingSession session) {
        finalizationHandler.markersChanged(session);
    }

    /** Stops admitting new starts and leaves existing finalizer callbacks valid. */
    void shutdown() {
        synchronized (lifecycleLock) {
            closed.set(true);
        }
    }

    /**
     * Ends every recording because the server stops.
     *
     * @return completes when each of them is published or failed; fails when a
     *         publication failed, after the others are finished nevertheless
     */
    CompletionStage<Void> stopForServer() {
        List<CompletionStage<RecordingSession>> finishing = new ArrayList<>();
        for (DefaultRecordingSession session : closeAndList()) {
            switch (session.status()) {
                case RECORDING ->
                        finishing.add(session.requestBudgetStop(ReplayCompletionReason.SERVER_SHUTDOWN));
                case FINALIZING -> finishing.add(session.finalizationStage());
                case INITIALIZING -> {
                    if (session.markShutdownFailed()) {
                        retire(session);
                        failures.settleLater(session.replayId(), ReplayFailureCode.SERVER_CRASH,
                                "recording initialization interrupted by server shutdown");
                    }
                }
                default -> {
                    // Already finished.
                }
            }
        }
        return CompletableFuture.allOf(finishing.stream()
                .map(CompletionStage::toCompletableFuture)
                .toArray(CompletableFuture[]::new));
    }

    /**
     * Fails what is still recording when the time for the shutdown is up.
     * Blocks.
     */
    void failOutstandingForShutdownTimeout() {
        List<DefaultRecordingSession> outstanding = closeAndList();
        // A sealed recording that is still publishing is not lost: its seal and its
        // catalog row stay, and the next start continues the publication.
        finalizationHandler.suspend();
        for (DefaultRecordingSession session : outstanding) {
            RecordingStatus status = session.status();
            if (status == RecordingStatus.FINALIZING || !session.markShutdownFailed()) {
                continue;
            }
            retire(session);
            session.completeFinalization(null,
                    new RecordingFailedException(session.replayId(), ReplayFailureCode.SERVER_CRASH,
                            "finalization exceeded the shutdown timeout", null));
            failures.settle(session.replayId(), ReplayFailureCode.SERVER_CRASH,
                    "recording finalization exceeded shutdown timeout");
        }
    }

    private List<DefaultRecordingSession> closeAndList() {
        synchronized (lifecycleLock) {
            closed.set(true);
            return List.copyOf(sessions.values());
        }
    }

    /** Removes a session sink idempotently from the central route. */
    void unregister(RecordingSessionId sessionId) {
        captureRouter.unregister(Objects.requireNonNull(sessionId, "sessionId"));
        sceneWatches.close(sessionId);
    }

    /** Like {@link #finalizeRecording}, for callers that must not block. */
    void finalizeLater(DefaultRecordingSession session, ReplayCompletionReason reason) {
        try {
            executor.execute(() -> finalizeRecording(session, reason));
        } catch (RuntimeException rejected) {
            finishFinalization(session);
            session.completeFinalization(null, rejected);
        }
    }

    /**
     * Publishes a recording that has ended and tells everybody who waits for
     * it. Blocks until it is available or failed.
     */
    void finalizeRecording(DefaultRecordingSession session, ReplayCompletionReason reason) {
        RecordingStatus previousStatus = session.status();
        try {
            finalizationHandler.finalize(session, reason);
        } catch (Throwable failure) {
            finishFinalization(session);
            session.completeFinalization(null, failure);
            return;
        }
        RecordingStatus finalStatus = session.status();
        finishFinalization(session);
        if (previousStatus != finalStatus) {
            publishEvent(new ReplayEventPublisher.RecordingStatusChanged(
                    session.id(),
                    session.replayId(),
                    previousStatus,
                    finalStatus,
                    Instant.now()));
        }
        if (finalStatus == RecordingStatus.AVAILABLE) {
            publishEvent(new ReplayEventPublisher.RecordingCompleted(
                    session.id(),
                    session.replayId(),
                    finalStatus,
                    Optional.of(reason),
                    Optional.empty(),
                    Instant.now()));
        }
        session.completeFinalization(session, null);
    }

    private void finishFinalization(DefaultRecordingSession session) {
        if (isTerminal(session.status())) {
            retire(session);
        } else {
            sessionUpdated(session);
        }
    }

    boolean isClosed() {
        return closed.get();
    }

    boolean isAdapterFailed() {
        return adapterFailed.get();
    }

    /**
     * Registers a new session and its capture sink. Registration precedes
     * the catalog transition to RECORDING: an INITIALIZING session rejects
     * packets, so this closes the capture gap without admitting data before
     * the catalog says RECORDING.
     *
     * @throws IllegalStateException when the coordinator is shutting down
     */
    void register(DefaultRecordingSession session) {
        synchronized (lifecycleLock) {
            if (closed.get()) {
                throw new FeatureUnavailableException("recording is shutting down");
            }
            sessions.put(session.id(), session);
            captureRouter.register(session);
            diagnostics.recordingStarted(session);
        }
    }

    /** Drops a session that never started, including its sink and diagnostics. */
    void forget(RecordingSessionId sessionId) {
        unregister(sessionId);
        sessions.remove(sessionId);
        diagnostics.recordingFinished(sessionId);
    }

    /**
     * Removes a terminal session from the registry and the diagnostics and
     * releases the capture state that finalization no longer needs.
     */
    void retire(DefaultRecordingSession session) {
        unregister(session.id());
        sessions.remove(session.id(), session);
        diagnostics.recordingFinished(session.id());
        session.releaseFinalizedState();
    }

    /** Publishes a recording whose writer is done. Blocks; called on the writer's thread. */
    void onAppenderSealed(
            DefaultRecordingSession session,
            RecordingSegmentAppender.RecordingArtifacts artifacts) {
        try {
            if (session.status() == RecordingStatus.FAILED
                    || session.status() == RecordingStatus.AVAILABLE) {
                return;
            }
            session.attachSealedArtifacts(artifacts);
            ReplayCompletionReason reason = session.requestedCompletionReason()
                    .or(() -> artifacts.completionReason())
                    .orElse(ReplayCompletionReason.MANUAL);
            finalizeRecording(session, reason);
        } catch (Throwable failure) {
            onAppenderFailure(session, ReplayFailureCode.CORRUPT_DATA, failure);
        }
    }

    /** Fails a recording whose writer failed. Blocks; called on the writer's thread. */
    void onAppenderFailure(
            DefaultRecordingSession session,
            ReplayFailureCode code,
            Throwable cause) {
        RecordingStatus expected = session.status();
        String description = RecordingFailures.describe(
                session.replayId(), session.id(), "recording writer", cause);
        if (!session.markWriterFailed(code, description)) {
            return;
        }
        LOGGER.log(System.Logger.Level.ERROR, description + ", code=" + code, cause);
        failures.publishFailure(session, expected, code);
        retire(session);
        failures.settle(session.replayId(), code, description);
        session.completeFinalization(null, cause);
    }

    private void failSession(
            DefaultRecordingSession session,
            RecordingStatus expectedStatus,
            ReplayFailureCode code,
            String stage,
            Throwable cause) {
        String description = RecordingFailures.describe(session.replayId(), session.id(), stage, cause);
        if (!session.markFailed(code, description)) {
            return;
        }
        LOGGER.log(System.Logger.Level.ERROR, description + ", code=" + code, cause);
        failures.publishFailure(session, expectedStatus, code);
        retire(session);
        failures.settleLater(session.replayId(), code, description);
    }

    void onLeaseLost(ReplayId replayId, Throwable cause) {
        for (DefaultRecordingSession session : sessions.values()) {
            if (replayId.equals(session.replayId())) {
                if (session.status() == RecordingStatus.FINALIZING) {
                    // The recording is sealed on disk and its publication retries; a lease
                    // lost to a database outage does not take the recording with it.
                    LOGGER.log(System.Logger.Level.WARNING,
                            "lease of finalizing recording " + replayId + " lost", cause);
                    return;
                }
                failSession(
                        session,
                        session.status(),
                        ReplayFailureCode.DATABASE_ERROR,
                        "recording lease lost",
                        cause);
                return;
            }
        }
    }

    private static boolean isTerminal(RecordingStatus status) {
        return status == RecordingStatus.AVAILABLE
                || status == RecordingStatus.FAILED
                || status == RecordingStatus.DELETING;
    }

    private static boolean isQueueOverflow(Throwable failure) {
        Throwable current = failure;
        while (current != null) {
            if (current instanceof SessionPacketQueue.QueueOverflowException) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    void publishEvent(ReplayEventPublisher.ReplayEvent event) {
        try {
            eventSink.accept(event);
        } catch (RuntimeException ignored) {
            // Event observers are diagnostic consumers and cannot change recording state.
        }
    }

    /** Runtime port that resolves Paper worlds/chunks into a core snapshot. */
    @FunctionalInterface
    interface ScopeResolver {
        ResolvedRecordingScope resolve(RecordingRequest request);
    }

    /** Opaque storage selection supplied by runtime composition. */
    record RecordingTarget(
            ReplayStorageBackend storageBackend,
            Function<ReplayId, String> storageKeyFactory,
            Function<ReplayId, Path> stagingDirectoryFactory) {
        RecordingTarget {
            Objects.requireNonNull(storageBackend, "storageBackend");
            Objects.requireNonNull(storageKeyFactory, "storageKeyFactory");
            Objects.requireNonNull(stagingDirectoryFactory, "stagingDirectoryFactory");
        }
    }

    /** Finalization boundary; the coordinator delegates to it exactly once. */
    @FunctionalInterface
    interface FinalizationHandler {
        void finalize(DefaultRecordingSession session, ReplayCompletionReason reason) throws IOException;

        /** A running recording kept a new marker, which is to be stored now. */
        default void markersChanged(DefaultRecordingSession session) {
        }

        /** Stops further publication attempts; sealed recordings are continued at the next start. */
        default void suspend() {
        }
    }
}
