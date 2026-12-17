package dev.voldechse.replayframework.runtime;

import dev.voldechse.replayframework.core.recording.DefaultContributionService;
import java.util.List;
import dev.voldechse.replayframework.core.metadata.MetadataRegistry;
import dev.voldechse.replayframework.core.marker.MarkerRegistry;
import com.google.inject.Guice;
import com.google.inject.Injector;
import com.google.inject.Key;
import com.google.inject.name.Names;
import dev.voldechse.replayframework.adapter.ReplayAdapter;
import dev.voldechse.replayframework.adapter.PaperAdapterHandle;
import dev.voldechse.replayframework.api.ReplayFramework;
import dev.voldechse.replayframework.api.ReplayDefaults;
import dev.voldechse.replayframework.api.playback.PlaybackBufferOptions;
import dev.voldechse.replayframework.api.recording.RecordingOptions;
import dev.voldechse.replayframework.api.recording.ReplayBudget;
import dev.voldechse.replayframework.api.diagnostics.ReplayDiagnosticsService;
import dev.voldechse.replayframework.api.event.ReplayEventPublisher;
import dev.voldechse.replayframework.api.metadata.ReplayMetadataService;
import dev.voldechse.replayframework.api.metadata.editor.MetadataEditorService;
import dev.voldechse.replayframework.api.playback.PlaybackService;
import dev.voldechse.replayframework.api.recording.RecordingService;
import dev.voldechse.replayframework.api.replay.ReplayService;
import dev.voldechse.replayframework.core.event.ReplayEventDispatcher;
import dev.voldechse.replayframework.core.diagnostics.ReplayDiagnostics;
import dev.voldechse.replayframework.core.playback.PlaybackRuntimeLifecycle;
import dev.voldechse.replayframework.core.playback.cache.DiskSegmentCache;
import dev.voldechse.replayframework.core.recording.RecordingLeaseManager;
import dev.voldechse.replayframework.core.recording.RecordingMaintenance;
import dev.voldechse.replayframework.core.recording.RecordingRecoveryService;
import dev.voldechse.replayframework.core.recording.RecordingRuntimeLifecycle;
import dev.voldechse.replayframework.database.postgresql.HibernateSessionFactory;
import dev.voldechse.replayframework.hook.ServerHook;
import dev.voldechse.replayframework.runtime.config.ReplayConfigurationLoader;
import dev.voldechse.replayframework.runtime.config.ReplayRuntimeConfiguration;
import dev.voldechse.replayframework.runtime.di.ReplayRuntimeModule;
import dev.voldechse.replayframework.storage.ReplayStorage;
import dev.voldechse.replayframework.storage.s3.S3ReplayStorage;
import dev.voldechse.replayframework.storage.sftp.SftpReplayStorage;
import java.util.Objects;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

/** Paper lifecycle owner for the internal runtime composition. */
public final class ReplayPaperPlugin extends JavaPlugin {
    private final AtomicBoolean shutdownRequested = new AtomicBoolean();
    private final AtomicBoolean serviceRegistered = new AtomicBoolean();
    private ExecutorService bootstrapExecutor;
    private CompletableFuture<RuntimeState> bootstrapFuture;
    private volatile PaperAdapterHandle adapterHandle;
    private volatile RuntimeState runtimeState;
    private volatile ViewerDisconnectListener disconnectListener;
    private volatile PluginOwnershipListener ownershipListener;

    @Override
    public void onEnable() {
        if (!serverIsHooked()) {
            disableAfterBootstrapFailure();
            return;
        }
        final ReplayAdapter adapter;
        try {
            // Paper-bound protocol and world ports are created before the
            // bootstrap worker starts so no NMS factory runs off-thread.
            adapterHandle = PaperAdapterSelector.open(this, failure -> getLogger().warning(
                    "Paper playback bridge failed: " + failure.getClass().getSimpleName()));
            adapter = adapterHandle.adapter();
            getLogger().info("Selected replay adapter " + adapter.descriptor().adapterId());
        } catch (Throwable failure) {
            try {
                closeAdapterHandle();
            } catch (Throwable closeFailure) {
                failure.addSuppressed(closeFailure);
            }
            getLogger().severe("Replay Framework adapter bootstrap failed: "
                    + safeFailureSummary(failure));
            disableAfterBootstrapFailure();
            return;
        }
        bootstrapExecutor = Executors.newSingleThreadExecutor(
                Thread.ofPlatform().name("replay-bootstrap-", 0).factory());
        bootstrapFuture = CompletableFuture.supplyAsync(
                () -> createRuntimeState(adapter),
                bootstrapExecutor);
        bootstrapFuture.whenComplete((state, failure) -> getServer().getScheduler().runTask(
                this,
                () -> completeBootstrap(state, failure)));
    }

    /**
     * The server hook is the only source of sounds, level events and
     * block-breaking progress, so the framework does not run without it.
     */
    private boolean serverIsHooked() {
        try {
            ServerHook.requireHooked(getServer().getClass().getClassLoader());
            return true;
        } catch (NoClassDefFoundError absent) {
            getLogger().severe("Replay Framework needs its Java agent. Start the server with"
                    + " -javaagent:replay-server-hook.jar before -jar");
        } catch (IllegalStateException unhooked) {
            getLogger().severe("Replay Framework does not fit this server: "
                    + safeFailureSummary(unhooked));
        }
        return false;
    }

    @Override
    public void onDisable() {
        shutdownRequested.set(true);
        unregisterService();

        PluginOwnershipListener ownership = ownershipListener;
        if (ownership != null) {
            ownershipListener = null;
            ownership.unregister();
        }

        ViewerDisconnectListener disconnects = disconnectListener;
        if (disconnects != null) {
            disconnectListener = null;
            disconnects.unregister();
        }

        RuntimeState current = runtimeState;
        if (current != null) {
            runtimeState = null;
            // On the server thread, so integrations still enabled learn of
            // the ended playbacks (RUNTIME_SHUTDOWN) before players are saved.
            current.closePlaybacksNow();
            // Paper may close the plugin classloader immediately after this
            // callback returns, so the owned graph must be resolved and
            // closed while the loader is still available.
            ReplayShutdownCoordinator.ShutdownResult result = current.awaitShutdown();
            if (result != null) {
                getLogger().info("Replay Framework shutdown completed: withinTimeout="
                        + result.completedWithinTimeout()
                        + ", forcedRecordings=" + result.forcedRecordingFailures()
                        + ", elapsed=" + result.elapsed());
            }
        }

        CompletableFuture<RuntimeState> pending = bootstrapFuture;
        if (pending != null && !pending.isDone()) {
            pending.whenComplete((state, failure) -> {
                if (state != null) {
                    closeAsync(state);
                } else {
                    closeAdapterHandle();
                }
            });
            pending.cancel(true);
        } else if (current == null) {
            closeAdapterHandle();
        }

        ExecutorService executor = bootstrapExecutor;
        if (executor != null) {
            executor.shutdown();
        }
    }

    private RuntimeState createRuntimeState(ReplayAdapter adapter) {
        ReplayRuntimeConfiguration configuration = new ReplayConfigurationLoader()
                .load(getDataFolder().toPath());
        ReplayRuntimeModule module = new ReplayRuntimeModule(
                this,
                configuration,
                adapter,
                message -> getLogger().warning(message));
        try {
            Injector injector = Guice.createInjector(module);
            return RuntimeState.from(
                    injector,
                    module,
                    this::closeAdapterHandle,
                    configuration.shutdown().timeout(),
                    getLogger()::warning);
        } catch (Throwable failure) {
            module.close();
            throw failure;
        }
    }

    private void completeBootstrap(RuntimeState state, Throwable failure) {
        if (shutdownRequested.get()) {
            if (state != null) {
                closeAsync(state);
            }
            return;
        }
        if (failure != null) {
            Throwable cause = unwrap(failure);
            closeAdapterHandle();
            getLogger().severe("Replay Framework bootstrap failed: "
                    + safeFailureSummary(cause));
            disableAfterBootstrapFailure();
            return;
        }
        final RecordingMaintenance maintenance;
        try {
            maintenance = state.injector().getInstance(RecordingMaintenance.class);
        } catch (Throwable bootstrapFailure) {
            state.close(getLogger()::warning);
            getLogger().severe("Replay Framework recovery wiring failed: "
                    + safeFailureSummary(bootstrapFailure));
            disableAfterBootstrapFailure();
            return;
        }
        try {
            maintenance.recoverNow().whenComplete((report, recoveryFailure) ->
                    getServer().getScheduler().runTask(this, () ->
                            finishBootstrap(state, maintenance, report, recoveryFailure)));
        } catch (Throwable recoveryFailure) {
            finishBootstrap(state, maintenance, null, recoveryFailure);
        }
    }

    private void finishBootstrap(
            RuntimeState state,
            RecordingMaintenance maintenance,
            RecordingRecoveryService.RecoveryReport report,
            Throwable recoveryFailure) {
        if (shutdownRequested.get()) {
            state.close(getLogger()::warning);
            return;
        }
        if (recoveryFailure != null) {
            getLogger().warning("Recording recovery failed; the periodic pass will retry: "
                    + safeFailureSummary(recoveryFailure));
        } else if (report != null) {
            getLogger().info("Recording recovery completed");
        }
        try {
            RecordingRuntimeLifecycle recording = state.injector()
                    .getInstance(RecordingRuntimeLifecycle.class);
            recording.start();
            state.installShutdownCoordinator();
            ViewerDisconnectListener disconnects = new ViewerDisconnectListener(
                    state.injector().getInstance(PlaybackRuntimeLifecycle.class));
            getServer().getPluginManager().registerEvents(disconnects, this);
            disconnectListener = disconnects;
            DefaultReplayFramework framework = new DefaultReplayFramework(
                    state.injector().getInstance(RecordingService.class),
                    runtimeDefaults(state.injector().getInstance(ReplayRuntimeConfiguration.class)),
                    state.injector().getInstance(PlaybackService.class),
                    state.injector().getInstance(ReplayService.class),
                    state.injector().getInstance(ReplayMetadataService.class),
                    state.injector().getInstance(MarkerRegistry.class),
                    state.injector().getInstance(DefaultContributionService.class),
                    state.injector().getInstance(MetadataEditorService.class),
                    state.injector().getInstance(ReplayEventPublisher.class),
                    state.injector().getInstance(ReplayDiagnosticsService.class),
                    () -> state.startShutdown());
            state.injector().getInstance(DefaultContributionService.class).serverThread(task -> {
                if (isEnabled()) {
                    getServer().getScheduler().runTask(this, task);
                }
            });
            state.installFramework(framework);
            // Before the service is published, so no registration goes unseen.
            PluginOwnershipListener ownership = new PluginOwnershipListener(this, List.of(
                    state.injector().getInstance(MetadataRegistry.class),
                    state.injector().getInstance(MarkerRegistry.class),
                    state.injector().getInstance(DefaultContributionService.class),
                    state.injector().getInstance(ReplayEventDispatcher.class)));
            getServer().getPluginManager().registerEvents(ownership, this);
            ownershipListener = ownership;
            getServer().getServicesManager().register(
                    ReplayFramework.class,
                    framework,
                    this,
                    ServicePriority.Normal);
            serviceRegistered.set(true);
            runtimeState = state;
            maintenance.startPeriodic();
            getLogger().info("Replay Framework enabled on Java "
                    + Runtime.version().feature());
        } catch (Throwable bootstrapFailure) {
            state.close(getLogger()::warning);
            getLogger().severe("Replay Framework publication failed: "
                    + safeFailureSummary(bootstrapFailure));
            disableAfterBootstrapFailure();
        }
    }

    private static ReplayDefaults runtimeDefaults(ReplayRuntimeConfiguration configuration) {
        ReplayRuntimeConfiguration.RecordingSettings recording = configuration.recording();
        ReplayRuntimeConfiguration.PlaybackSettings playback = configuration.playback();
        return new ReplayDefaults(
                ReplayBudget.builder()
                        .maxSegmentBytes(recording.maxSegmentBytes())
                        .maxSegmentDuration(recording.maxSegmentDuration())
                        .maxQueueBytes(recording.maxQueueBytes())
                        .build(),
                RecordingOptions.builder()
                        .checkpointInterval(recording.checkpointInterval())
                        .build(),
                PlaybackBufferOptions.builder()
                        .preloadAhead(playback.preloadAhead())
                        .retainBehind(playback.retainBehind())
                        .minimumResumeBuffer(playback.minimumResumeBuffer())
                        .memoryBudgetBytes(playback.memoryBudgetBytes())
                        .diskBudgetBytes(playback.diskBudgetBytes())
                        .maxParallelFetches(playback.maxParallelFetches())
                        .build());
    }

    private void disableAfterBootstrapFailure() {
        getServer().getScheduler().runTask(this, () ->
                getServer().getPluginManager().disablePlugin(this));
    }

    private void unregisterService() {
        if (serviceRegistered.compareAndSet(true, false)) {
            RuntimeState current = runtimeState;
            if (current != null && current.framework() != null) {
                getServer().getServicesManager().unregister(
                        ReplayFramework.class,
                        current.framework());
            }
        }
    }

    private void closeAsync(RuntimeState state) {
        if (state.hasShutdownCoordinator()) {
            state.startShutdown();
            return;
        }
        ExecutorService executor = bootstrapExecutor;
        if (executor == null || executor.isShutdown()) {
            state.close(getLogger()::warning);
            return;
        }
        try {
            executor.execute(() -> state.close(getLogger()::warning));
        } catch (RuntimeException rejected) {
            state.close(getLogger()::warning);
        }
    }

    private void closeAdapterHandle() {
        PaperAdapterHandle current = adapterHandle;
        if (current != null) {
            adapterHandle = null;
            current.close();
        }
    }

    private static Throwable unwrap(Throwable failure) {
        if (failure instanceof CompletionException
                || failure instanceof java.util.concurrent.ExecutionException) {
            return failure.getCause() == null ? failure : failure.getCause();
        }
        return failure;
    }

    private static String safeFailureSummary(Throwable failure) {
        String message = failure.getMessage();
        if (message == null || message.isBlank()) {
            return failure.getClass().getSimpleName();
        }
        String sanitized = message
                .replaceAll("(?i)(password|token|secret)(\\s*[=:]\\s*)[^,\\]\\r\\n]+",
                        "$1$2<redacted>")
                .replaceAll("\\r?\\n", " | ");
        if (sanitized.length() > 2000) {
            sanitized = sanitized.substring(0, 2000) + "…";
        }
        return failure.getClass().getSimpleName() + ": " + sanitized;
    }

    private static final class RuntimeState {
        private final Injector injector;
        private final ReplayRuntimeModule module;
        private final Runnable adapterResourcesCloser;
        private final Duration shutdownTimeout;
        private final Consumer<String> logger;
        private final AtomicBoolean closed = new AtomicBoolean();
        private final AtomicBoolean sharedResourcesClosed = new AtomicBoolean();
        private volatile DefaultReplayFramework framework;
        private volatile ReplayShutdownCoordinator shutdownCoordinator;

        private RuntimeState(
                Injector injector,
                ReplayRuntimeModule module,
                Runnable adapterResourcesCloser,
                Duration shutdownTimeout,
                Consumer<String> logger) {
            this.injector = Objects.requireNonNull(injector, "injector");
            this.module = Objects.requireNonNull(module, "module");
            this.adapterResourcesCloser = Objects.requireNonNull(
                    adapterResourcesCloser,
                    "adapterResourcesCloser");
            this.shutdownTimeout = Objects.requireNonNull(shutdownTimeout, "shutdownTimeout");
            this.logger = Objects.requireNonNull(logger, "logger");
        }

        private static RuntimeState from(
                Injector injector,
                ReplayRuntimeModule module,
                Runnable adapterResourcesCloser,
                Duration shutdownTimeout,
                Consumer<String> logger) {
            return new RuntimeState(
                    injector,
                    module,
                    adapterResourcesCloser,
                    shutdownTimeout,
                    logger);
        }

        private Injector injector() {
            return injector;
        }

        private DefaultReplayFramework framework() {
            return framework;
        }

        private void installFramework(DefaultReplayFramework framework) {
            this.framework = Objects.requireNonNull(framework, "framework");
        }

        private void installShutdownCoordinator() {
            ReplayDiagnostics diagnostics = injector.getInstance(ReplayDiagnostics.class);
            ScheduledExecutorService scheduler = injector.getInstance(Key.get(
                    ScheduledExecutorService.class,
                    Names.named("replay-shutdown-scheduler")));
            shutdownCoordinator = new ReplayShutdownCoordinator(
                    shutdownTimeout,
                    scheduler,
                    new ReplayShutdownCoordinator.ShutdownActions() {
                        @Override
                        public java.util.concurrent.CompletionStage<Void> beginRecordingShutdown() {
                            return injector.getInstance(RecordingRuntimeLifecycle.class)
                                    .shutdownForServer();
                        }

                        @Override
                        public java.util.concurrent.CompletionStage<Void> failOutstandingRecordings() {
                            return injector.getInstance(RecordingRuntimeLifecycle.class)
                                    .failOutstandingForShutdownTimeout();
                        }

                        @Override
                        public java.util.concurrent.CompletionStage<Void> closePlaybacks() {
                            return injector.getInstance(PlaybackRuntimeLifecycle.class)
                                    .shutdownForRuntime();
                        }

                        @Override
                        public java.util.concurrent.CompletionStage<Void> releaseLeases() {
                            injector.getInstance(RecordingLeaseManager.class).close();
                            return CompletableFuture.completedFuture(null);
                        }

                        @Override
                        public void closeSharedResources() {
                            RuntimeState.this.closeSharedResources();
                        }
                    },
                    diagnostics::snapshot);
        }

        /** Starts closing every playback; the shutdown coordinator later awaits the same stage. */
        private void closePlaybacksNow() {
            try {
                injector.getInstance(PlaybackRuntimeLifecycle.class).shutdownForRuntime();
            } catch (RuntimeException failure) {
                logger.accept("Replay Framework could not close playbacks: "
                        + safeFailureSummary(failure));
            }
        }

        private boolean hasShutdownCoordinator() {
            return shutdownCoordinator != null;
        }

        private void startShutdown() {
            ReplayShutdownCoordinator coordinator = shutdownCoordinator;
            if (coordinator == null) {
                close(logger);
                return;
            }
            coordinator.shutdown().exceptionally(failure -> {
                logger.accept("Replay Framework shutdown failed: "
                        + safeFailureSummary(failure));
                return null;
            });
        }

        private ReplayShutdownCoordinator.ShutdownResult awaitShutdown() {
            ReplayShutdownCoordinator coordinator = shutdownCoordinator;
            if (coordinator == null) {
                close(logger);
                return null;
            }
            return coordinator.await(shutdownTimeout);
        }

        private void close(Consumer<String> logger) {
            if (!closed.compareAndSet(false, true)) {
                return;
            }
            // Session owners close first; shared executors and external clients
            // remain alive until no component can submit new work.
            closeStep("playback", () -> injector.getInstance(PlaybackRuntimeLifecycle.class).close(), logger);
            closeStep("recording", () -> injector.getInstance(RecordingRuntimeLifecycle.class).close(), logger);
            closeStep("leases", () -> injector.getInstance(RecordingLeaseManager.class).close(), logger);
            closeSharedResources(logger);
        }

        private void closeSharedResources() {
            closeSharedResources(logger);
        }

        private void closeSharedResources(Consumer<String> logger) {
            if (!sharedResourcesClosed.compareAndSet(false, true)) {
                return;
            }
            closeStep("segment cache", () -> injector.getInstance(DiskSegmentCache.class).close(), logger);
            closeStep("events", () -> injector.getInstance(ReplayEventDispatcher.class).close(), logger);
            closeStep("paper adapter resources", adapterResourcesCloser, logger);
            closeStep("storage", () -> closeStorage(injector.getInstance(ReplayStorage.class)), logger);
            closeStep("database", () -> injector.getInstance(HibernateSessionFactory.class).close(), logger);
            closeStep("recording maintenance",
                    () -> injector.getInstance(RecordingMaintenance.class).close(), logger);
            closeStep("recording scheduler", () -> injector.getInstance(
                    Key.get(ScheduledExecutorService.class,
                            Names.named("replay-recording-scheduler"))).shutdown(), logger);
            closeStep("runtime executor", module::close, logger);
        }

        private static void closeStorage(ReplayStorage storage) {
            if (storage instanceof S3ReplayStorage s3) {
                s3.close();
            } else if (storage instanceof SftpReplayStorage sftp) {
                sftp.close().toCompletableFuture().join();
            }
        }

        private static void closeStep(String name, Runnable action, Consumer<String> logger) {
            try {
                action.run();
            } catch (Throwable failure) {
                logger.accept("Replay Framework " + name + " shutdown failed: "
                        + safeFailureSummary(failure));
            }
        }
    }

}
