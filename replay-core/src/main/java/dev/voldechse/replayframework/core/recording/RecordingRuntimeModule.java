package dev.voldechse.replayframework.core.recording;

import com.google.inject.AbstractModule;
import com.google.inject.Provides;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import dev.voldechse.replayframework.api.diagnostics.RecordingIncidents;
import dev.voldechse.replayframework.adapter.PacketRegistry;
import dev.voldechse.replayframework.adapter.ReplayAdapter;
import dev.voldechse.replayframework.api.recording.CapturePolicy;
import dev.voldechse.replayframework.api.recording.RecordingService;
import dev.voldechse.replayframework.api.replay.ReplayStorageBackend;
import dev.voldechse.replayframework.core.artifact.ReplayArtifactPublisher;
import dev.voldechse.replayframework.core.capture.CaptureRouter;
import com.google.inject.multibindings.OptionalBinder;
import dev.voldechse.replayframework.core.diagnostics.ReplayDiagnostics;
import dev.voldechse.replayframework.core.diagnostics.ServerProbe;
import dev.voldechse.replayframework.core.event.ReplayEventDispatcher;
import dev.voldechse.replayframework.core.port.LeaseRepository;
import dev.voldechse.replayframework.core.port.ReplayRepository;
import dev.voldechse.replayframework.format.index.ReplayIndexWriter;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;

/** Internal Guice composition for the asynchronous recording pipeline. */
public final class RecordingRuntimeModule extends AbstractModule {
    private final ReplayAdapter adapter;
    private final ReplayStorageBackend storageBackend;
    private final RecordingWorkspaces workspaces;
    private final java.time.Duration publishRetryWindow;

    public RecordingRuntimeModule(
            ReplayAdapter adapter,
            ReplayStorageBackend storageBackend,
            Path workspaceRoot,
            java.time.Duration publishRetryWindow) {
        this.publishRetryWindow = Objects.requireNonNull(publishRetryWindow, "publishRetryWindow");
        this.adapter = Objects.requireNonNull(adapter, "adapter");
        this.storageBackend = Objects.requireNonNull(storageBackend, "storageBackend");
        this.workspaces = new RecordingWorkspaces(workspaceRoot);
    }

    @Override
    protected void configure() {
        bind(PacketRegistry.class).toInstance(adapter.packetRegistry());
        bind(RecordingCoordinatorReference.class).in(Singleton.class);
        // The runtime sets the Paper probe; without one, diagnostics hold no load data.
        OptionalBinder.newOptionalBinder(binder(), ServerProbe.class)
                .setDefault().toInstance(ServerProbe.NONE);
    }

    @Provides
    @Singleton
    RecordingCoordinator.ScopeResolver provideScopeResolver() {
        return request -> java.util.concurrent.CompletableFuture.completedFuture(
                new ResolvedRecordingScope(
                        request.scope(),
                        0L,
                        request.scope().worlds(),
                        request.scope().regions(),
                        CapturePolicy.builder().build(),
                        request.participants()));
    }

    @Provides
    @Singleton
    DefaultContributionService provideContributionService(RecordingCoordinator coordinator) {
        return coordinator.contributions();
    }

    @Provides
    @Singleton
    dev.voldechse.replayframework.core.playback.PlaybackContributions providePlaybackContributions(
            DefaultContributionService service) {
        return service;
    }

    @Provides
    @Singleton
    RecordingCoordinator.RecordingTarget provideRecordingTarget() {
        return new RecordingCoordinator.RecordingTarget(
                storageBackend,
                dev.voldechse.replayframework.api.id.ReplayId::toString,
                workspaces::create);
    }

    @Provides
    @Singleton
    RecordingWorkspaces provideRecordingWorkspaces() {
        return workspaces;
    }

    @Provides
    @Singleton
    CaptureRouter provideCaptureRouter(
            PacketRegistry registry,
            RecordingCoordinatorReference reference,
            ReplayDiagnostics diagnostics) {
        CaptureRouter router = new CaptureRouter(
                registry,
                reference::adapterFailure,
                reference::sinkFailure);
        router.observeAborts(cause -> diagnostics.recordingIncident(
                RecordingIncidents.Kind.CAPTURE_FAILURE, null, cause));
        return router;
    }

    @Provides
    @Singleton
    RecordingLeaseManager provideLeaseManager(
            LeaseRepository repository,
            Clock clock,
            @Named("replay-recording-scheduler") ScheduledExecutorService scheduler,
            Executor callbackExecutor,
            ReplayDiagnostics diagnostics) {
        RecordingLeaseManager manager =
                new RecordingLeaseManager(repository, clock, scheduler, callbackExecutor);
        manager.observeRetries((replayId, cause) -> diagnostics.recordingIncident(
                RecordingIncidents.Kind.LEASE_RENEWAL_RETRY, replayId, cause));
        return manager;
    }

    @Provides
    @Singleton
    @Named("replay-recording-scheduler")
    ScheduledExecutorService provideRecordingScheduler() {
        ThreadFactory factory = Thread.ofPlatform().name("replay-recording-heartbeat-", 0).factory();
        return Executors.newScheduledThreadPool(1, factory);
    }

    @Provides
    @Singleton
    ReplayFinalizer provideReplayFinalizer(
            ReplayRepository repository,
            ReplayArtifactPublisher artifactPublisher,
            ReplayIndexWriter indexWriter,
            ReplayAdapter replayAdapter,
            RecordingLeaseManager leaseManager,
            dev.voldechse.replayframework.api.metadata.ReplayMetadataService metadata,
            Executor executor,
            Clock clock,
            ReplayDiagnostics diagnostics) {
        ReplayFinalizer finalizer = new ReplayFinalizer(
                repository,
                artifactPublisher,
                indexWriter,
                replayAdapter,
                leaseManager,
                new MetadataMarkerWriter(metadata),
                executor,
                clock,
                workspaces::delete,
                publishRetryWindow);
        finalizer.reportTo(diagnostics);
        return finalizer;
    }

    @Provides
    @Singleton
    RecordingResumption provideRecordingResumption(ReplayFinalizer finalizer) {
        return finalizer;
    }

    @Provides
    @Singleton
    RecordingCoordinator provideRecordingCoordinator(
            ReplayAdapter replayAdapter,
            CaptureRouter captureRouter,
            ReplayRepository repository,
            RecordingCoordinator.ScopeResolver scopeResolver,
            RecordingCoordinator.RecordingTarget target,
            ReplayFinalizer finalizer,
            RecordingLeaseManager leaseManager,
            Executor executor,
            ReplayEventDispatcher events,
            RecordingCoordinatorReference reference,
            ReplayDiagnostics diagnostics,
            ServerProbe serverProbe,
            WorldDimensions worldDimensions) {
        RecordingCoordinator coordinator = new RecordingCoordinator(
                replayAdapter,
                captureRouter,
                repository,
                scopeResolver,
                target,
                finalizer,
                leaseManager,
                executor,
                events::publish,
                diagnostics,
                serverProbe,
                worldDimensions);
        reference.bind(coordinator);
        return coordinator;
    }

    @Provides
    @Singleton
    RecordingService provideRecordingService(RecordingCoordinator coordinator) {
        return new DefaultRecordingService(coordinator);
    }

    @Provides
    @Singleton
    RecordingRuntimeLifecycle provideLifecycle(
            ReplayAdapter replayAdapter,
            CaptureRouter captureRouter,
            RecordingCoordinator coordinator) {
        return new RecordingRuntimeLifecycle(replayAdapter, captureRouter, coordinator);
    }

    /** Deferred failure callbacks break the CaptureRouter/coordinator cycle. */
    static final class RecordingCoordinatorReference {
        private volatile RecordingCoordinator coordinator;

        void bind(RecordingCoordinator coordinator) {
            this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
        }

        void adapterFailure(Throwable failure) {
            RecordingCoordinator current = coordinator;
            if (current != null) {
                current.onAdapterFailure(failure);
            }
        }

        void sinkFailure(
                dev.voldechse.replayframework.api.id.RecordingSessionId sessionId,
                Throwable failure) {
            RecordingCoordinator current = coordinator;
            if (current != null) {
                current.onSinkFailure(sessionId, failure);
            }
        }
    }
}
