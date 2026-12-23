package dev.voldechse.replayframework.core.recording.session;

import dev.voldechse.replayframework.adapter.AdapterDescriptor;
import dev.voldechse.replayframework.adapter.ReplayAdapter;
import dev.voldechse.replayframework.adapter.capture.SceneObservation;
import dev.voldechse.replayframework.adapter.checkpoint.BarrierCheckpointRequest;
import dev.voldechse.replayframework.adapter.checkpoint.CheckpointTask;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.event.ReplayEventPublisher;
import dev.voldechse.replayframework.api.failure.FeatureUnavailableException;
import dev.voldechse.replayframework.api.failure.ReplayFailureCode;
import dev.voldechse.replayframework.api.failure.ReplayStorageException;
import dev.voldechse.replayframework.api.id.RecordingSessionId;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.recording.RecordingFailedException;
import dev.voldechse.replayframework.api.recording.RecordingRequest;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.core.async.Background;
import dev.voldechse.replayframework.core.diagnostics.ServerProbe;
import dev.voldechse.replayframework.core.port.ReplayRepository;
import dev.voldechse.replayframework.core.recording.track.WorldDimensions;
import dev.voldechse.replayframework.core.recording.writer.CheckpointScheduler;
import dev.voldechse.replayframework.core.recording.writer.RecordingDiagnosticsCollector;
import dev.voldechse.replayframework.core.recording.writer.RecordingSegmentAppender;
import dev.voldechse.replayframework.core.recording.writer.SessionPacketQueue;
import dev.voldechse.replayframework.format.ReplayFormatVersions;
import dev.voldechse.replayframework.format.diagnostics.RecordingDiagnostics;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The start of one recording, one step after the other: create the catalog
 * row, take the lease, verify the adapter and resolve the scope, register the
 * session, activate it, start its writer and wait for the first checkpoint.
 * That is where the recording {@linkplain #begin begins}, and only then the
 * catalog moves to RECORDING. A step that fails fails the start and the
 * catalog row.
 *
 * <p>It blocks and runs on a virtual thread.</p>
 */
final class RecordingInitialization {
    private final RecordingCoordinator coordinator;
    private final Services services;
    private final RecordingRequest request;
    private final RecordingSessionId sessionId;
    private final ReplayId replayId;

    RecordingInitialization(
            RecordingCoordinator coordinator,
            Services services,
            RecordingRequest request,
            RecordingSessionId sessionId,
            ReplayId replayId) {
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
        this.services = Objects.requireNonNull(services, "services");
        this.request = Objects.requireNonNull(request, "request");
        this.sessionId = Objects.requireNonNull(sessionId, "sessionId");
        this.replayId = Objects.requireNonNull(replayId, "replayId");
    }

    /**
     * Starts the recording.
     *
     * @return the session, once its first checkpoint is written
     */
    DefaultRecordingSession run() throws IOException {
        ReplayRepository.ReplayCreate row = replayCreate();
        try {
            services.replayRepository().create(row);
        } catch (RuntimeException failure) {
            throw new StepFailure(ReplayFailureCode.DATABASE_ERROR, "replay creation", failure).publicForm(replayId);
        }
        DefaultRecordingSession session = null;
        CompletableFuture<Void> begun = new CompletableFuture<>();
        try {
            ResolvedRecordingScope scope = prepare();
            session = register(scope);
            // Whatever ends the session before its first checkpoint ends the start.
            session.completion().thenAccept(ended -> begun.completeExceptionally(
                    neverBegun(ended.failureCode().orElse(ReplayFailureCode.INTERNAL_ERROR), null)));
            activate(session, begun);
        } catch (StepFailure failure) {
            String description = RecordingFailures.describe(
                    replayId, session == null ? null : sessionId, failure.stage, failure.getCause());
            if (session != null) {
                session.markFailed(failure.code, description);
                coordinator.retire(session);
            }
            services.failures().settle(replayId, failure.code, description);
            throw failure.publicForm(replayId);
        }
        // From here on the writer owns the session, also its failure.
        try {
            Background.await(begun);
            return session;
        } catch (RecordingFailedException failure) {
            // Whoever hears of the failure finds it in the catalog.
            services.failures().settle(replayId, failure.code(), RecordingFailures.describe(
                    replayId, sessionId, "first checkpoint", failure.getCause() == null ? failure : failure.getCause()));
            throw failure;
        }
    }

    private RecordingFailedException neverBegun(ReplayFailureCode code, Throwable cause) {
        return new RecordingFailedException(replayId, code, "first checkpoint", cause);
    }

    private ReplayRepository.ReplayCreate replayCreate() {
        AdapterDescriptor descriptor = Objects.requireNonNull(
                services.adapter().descriptor(), "adapter.descriptor");
        return new ReplayRepository.ReplayCreate(
                replayId,
                request.title(),
                request.description(),
                descriptor.adapterId(),
                descriptor.protocolVersion(),
                ReplayFormatVersions.Artifact.MANIFEST.current(),
                descriptor.payloadVersion(),
                Instant.now(),
                Document.empty());
    }

    private ResolvedRecordingScope prepare() {
        requireRunning();
        step(ReplayFailureCode.DATABASE_ERROR, "recording lease",
                () -> services.leaseManager().acquire(replayId, coordinator::onLeaseLost));
        requireRunning();
        step(ReplayFailureCode.INCOMPATIBLE_ADAPTER, "adapter verification", () -> {
            services.adapter().verifyDescriptorAndRegistry();
            return null;
        });
        return step(ReplayFailureCode.INTERNAL_ERROR, "scope resolution",
                () -> services.scopeResolver().resolve(request).withCapturePolicy(request.capturePolicy()));
    }

    private DefaultRecordingSession register(ResolvedRecordingScope scope) {
        requireRunning();
        return step(ReplayFailureCode.INTERNAL_ERROR, "capture sink registration", () -> {
            DefaultRecordingSession session = new DefaultRecordingSession(
                    sessionId,
                    replayId,
                    request,
                    scope,
                    new SessionPacketQueue(
                            request.budget().maxQueueBytes().orElse(request.budget().maxSegmentBytes())),
                    coordinator);
            try {
                coordinator.register(session);
            } catch (RuntimeException failure) {
                coordinator.forget(sessionId);
                throw failure;
            }
            return session;
        });
    }

    /**
     * The recording begins: its first checkpoint is written, and the point it
     * describes is position zero. The catalog, the events and the caller of
     * the start hear of it now. This runs on the writer, which goes on
     * afterwards, so a recording is never finalized before it has begun.
     *
     * @param captureTimeNanos position zero on the clock of the capture points
     */
    private void begin(DefaultRecordingSession session, long captureTimeNanos, CompletableFuture<Void> begun) {
        Instant startedAt = Instant.now().minusNanos(System.nanoTime() - captureTimeNanos);
        try {
            services.replayRepository().transition(new ReplayRepository.ReplayTransition(
                    replayId,
                    RecordingStatus.INITIALIZING,
                    RecordingStatus.RECORDING,
                    Optional.of(startedAt),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty()));
        } catch (RuntimeException failure) {
            throw ReplayStorageException.database("the catalog could not begin recording " + replayId, failure);
        }
        session.begin(captureTimeNanos);
        if (session.status() == RecordingStatus.FAILED) {
            // It failed meanwhile, and whoever settled that may have met the row before it moved on.
            services.failures().settle(replayId, session.failureCode().orElse(ReplayFailureCode.INTERNAL_ERROR),
                    session.failureDescription().orElse("recording failed before it began"));
            return;
        }
        coordinator.publishEvent(new ReplayEventPublisher.RecordingStatusChanged(
                session.id(),
                session.replayId(),
                RecordingStatus.INITIALIZING,
                RecordingStatus.RECORDING,
                Instant.now()));
        begun.complete(null);
    }

    private void activate(DefaultRecordingSession session, CompletableFuture<Void> begun) {
        requireRunning();
        step(ReplayFailureCode.INTERNAL_ERROR, "session activation", () -> {
            session.activate();
            // Opened only now: a session rejects packets until it is
            // active, and what an observer sends first must not be lost.
            SceneObservation.Watch watch = services.sceneWatches().open(session, request);
            startWriter(session, watch, begun);
            return null;
        });
    }

    private void requireRunning() {
        if (coordinator.isClosed()) {
            throw new StepFailure(ReplayFailureCode.SERVER_CRASH, "server shutdown",
                    new FeatureUnavailableException("recording is shutting down"));
        }
        if (coordinator.isAdapterFailed()) {
            throw new StepFailure(ReplayFailureCode.ADAPTER_ERROR, "adapter capture failure",
                    new IllegalStateException("adapter is failed"));
        }
    }

    private static <T> T step(ReplayFailureCode code, String stage, Supplier<T> work) {
        try {
            return work.get();
        } catch (RuntimeException | LinkageError failure) {
            throw new StepFailure(code, stage, failure);
        }
    }

    private RecordingDiagnosticsCollector diagnosticsCollector(
            DefaultRecordingSession session, ReplayAdapter adapter) {
        RecordingDiagnosticsCollector.Fixed fixed = RecordingDiagnosticsCollector.Fixed.of(
                adapter.descriptor(),
                adapter.packetRegistry(),
                request.budget(),
                request.options().checkpointInterval());
        SessionPacketQueue queue = session.queue();
        return new RecordingDiagnosticsCollector(
                fixed,
                services.serverProbe(),
                session::recordingStartCaptureTimeNanos,
                () -> new RecordingDiagnostics.Health(
                        queue.peakBytes(),
                        queue.maxBytes(),
                        session.outOfScope()));
    }

    /** Attaches and starts the session's writer, with its checkpoint schedule. */
    private void startWriter(
            DefaultRecordingSession session, SceneObservation.Watch watch, CompletableFuture<Void> begun) {
        ReplayAdapter adapter = services.adapter();
        Path workspace = Objects.requireNonNull(
                services.workspaceFactory().apply(session.replayId()), "workspaceFactory returned null");
        CheckpointScheduler scheduler = new CheckpointScheduler(
                request.options().checkpointInterval(),
                adapter.checkpointEncoder(),
                () -> checkpointRequest(watch));
        RecordingSegmentAppender appender = new RecordingSegmentAppender(
                workspace,
                adapter.descriptor().adapterId(),
                session.recordingStartCaptureTimeNanos(),
                session.queue(),
                request.budget(),
                scheduler,
                session::requestBudgetStop,
                (code, cause) -> {
                    // A recording that fails before its first checkpoint never started.
                    begun.completeExceptionally(neverBegun(code, cause));
                    coordinator.onAppenderFailure(session, code, cause);
                },
                artifacts -> coordinator.onAppenderSealed(session, artifacts),
                services.worldDimensions(),
                captureTimeNanos -> begin(session, captureTimeNanos, begun),
                Optional.of(diagnosticsCollector(session, adapter)));
        session.attachAppender(appender);
        session.startAppender();
    }

    /**
     * One task per track type that has state at a barrier. A checkpoint must
     * hold what the stream after it refers to, which is everything the
     * observers see at that moment. Observers that follow players move, so the
     * coverage is asked for each checkpoint, and the subjects when it opens.
     */
    private BarrierCheckpointRequest checkpointRequest(SceneObservation.Watch watch) {
        return new BarrierCheckpointRequest(
                watch.coverage(),
                request.scope().chunkLoadingPolicy(),
                List.of(
                        new CheckpointTask.Global(request.options().scoreboard()),
                        new CheckpointTask.Terrain(),
                        new CheckpointTask.Worlds(),
                        new CheckpointTask.Subjects(watch::subjects),
                        new CheckpointTask.Containers()));
    }

    /** A step that failed, with the code and the name the catalog and the caller are told. */
    private static final class StepFailure extends RuntimeException {
        private final ReplayFailureCode code;
        private final String stage;

        private StepFailure(ReplayFailureCode code, String stage, Throwable cause) {
            super(stage, cause);
            this.code = code;
            this.stage = stage;
        }

        /** What the caller of the start gets; a mistake of the caller and a shutdown stay as they are. */
        private RuntimeException publicForm(ReplayId replayId) {
            return switch (getCause()) {
                case IllegalArgumentException mistake -> mistake;
                case FeatureUnavailableException unavailable -> unavailable;
                case Throwable cause -> new RecordingFailedException(replayId, code, stage, cause);
            };
        }
    }

    /** What every start uses. */
    record Services(
            ReplayAdapter adapter,
            ReplayRepository replayRepository,
            RecordingCoordinator.ScopeResolver scopeResolver,
            Function<ReplayId, Path> workspaceFactory,
            RecordingLeaseManager leaseManager,
            RecordingFailures failures,
            SceneWatches sceneWatches,
            ServerProbe serverProbe,
            WorldDimensions worldDimensions) {
        Services {
            Objects.requireNonNull(worldDimensions, "worldDimensions");
            Objects.requireNonNull(serverProbe, "serverProbe");
            Objects.requireNonNull(adapter, "adapter");
            Objects.requireNonNull(replayRepository, "replayRepository");
            Objects.requireNonNull(scopeResolver, "scopeResolver");
            Objects.requireNonNull(workspaceFactory, "workspaceFactory");
            Objects.requireNonNull(leaseManager, "leaseManager");
            Objects.requireNonNull(failures, "failures");
            Objects.requireNonNull(sceneWatches, "sceneWatches");
        }
    }
}
