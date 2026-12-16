package dev.voldechse.replayframework.runtime.di;

import com.google.inject.AbstractModule;
import com.google.inject.Provides;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import dev.voldechse.replayframework.adapter.ReplayAdapter;
import dev.voldechse.replayframework.api.diagnostics.ReplayDiagnosticsService;
import dev.voldechse.replayframework.core.report.BytebinReportStore;
import dev.voldechse.replayframework.core.report.DefaultReplayDiagnosticsService;
import dev.voldechse.replayframework.core.inspect.DefaultPacketInspectionService;
import dev.voldechse.replayframework.core.inspect.remote.DefaultRemoteInspectionService;
import dev.voldechse.replayframework.core.remote.LifetimePolicy;
import dev.voldechse.replayframework.core.remote.RelaySessions;
import dev.voldechse.replayframework.core.remote.WebSocketRelayConnector;
import dev.voldechse.replayframework.core.report.ReplayReportBuilder;
import dev.voldechse.replayframework.core.report.ReportPublisher;
import dev.voldechse.replayframework.core.report.ReportStore;
import dev.voldechse.replayframework.core.report.SessionReportCodec;
import dev.voldechse.replayframework.api.event.ReplayEventPublisher;
import dev.voldechse.replayframework.api.metadata.ReplayMetadataService;
import dev.voldechse.replayframework.api.metadata.editor.MetadataEditorService;
import dev.voldechse.replayframework.core.metadata.MetadataDecoder;
import dev.voldechse.replayframework.core.metadata.MetadataRegistry;
import dev.voldechse.replayframework.core.metadata.edit.DefaultMetadataEditorService;
import dev.voldechse.replayframework.core.port.MetadataRepository;
import dev.voldechse.replayframework.api.replay.ReplayService;
import dev.voldechse.replayframework.api.replay.ReplayStorageBackend;
import dev.voldechse.replayframework.core.artifact.ArtifactIntegrityVerifier;
import dev.voldechse.replayframework.core.artifact.ReplayArtifactPublisher;
import dev.voldechse.replayframework.core.artifact.ReplayArtifactReader;
import dev.voldechse.replayframework.core.event.ReplayEventDispatcher;
import com.google.inject.multibindings.OptionalBinder;
import dev.voldechse.replayframework.core.diagnostics.ReplayDiagnostics;
import dev.voldechse.replayframework.core.diagnostics.ServerProbe;
import dev.voldechse.replayframework.core.playback.metrics.PlaybackDiagnosticsSettings;
import dev.voldechse.replayframework.runtime.PaperServerProbe;
import dev.voldechse.replayframework.core.metadata.DefaultReplayMetadataService;
import dev.voldechse.replayframework.core.playback.PlaybackRuntimeModule;
import dev.voldechse.replayframework.core.playback.ObserverPlacementService;
import dev.voldechse.replayframework.core.playback.cache.SegmentCache;
import dev.voldechse.replayframework.core.playback.cache.DiskSegmentCache;
import dev.voldechse.replayframework.core.recording.RecordingLeaseManager;
import dev.voldechse.replayframework.core.recording.RecordingMaintenance;
import dev.voldechse.replayframework.core.recording.RecordingResumption;
import dev.voldechse.replayframework.core.recording.RecordingRecoveryService;
import dev.voldechse.replayframework.core.recording.RecordingRuntimeModule;
import dev.voldechse.replayframework.core.recording.RecordingWorkspaces;
import dev.voldechse.replayframework.core.port.LeaseRepository;
import dev.voldechse.replayframework.core.port.ReplayRepository;
import dev.voldechse.replayframework.core.replay.DefaultReplayService;
import dev.voldechse.replayframework.database.postgresql.PostgresModule;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpointReader;
import dev.voldechse.replayframework.format.index.ReplayIndexReader;
import dev.voldechse.replayframework.format.manifest.ReplayManifestCodec;
import dev.voldechse.replayframework.format.segment.ReplaySegmentReader;
import dev.voldechse.replayframework.runtime.PaperObserverPlacementService;
import dev.voldechse.replayframework.runtime.PaperWorldDimensions;
import dev.voldechse.replayframework.core.recording.WorldDimensions;
import dev.voldechse.replayframework.runtime.config.ReplayRuntimeConfiguration;
import java.net.URI;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.bukkit.plugin.java.JavaPlugin;

/** Main runtime composition root for storage, database, core and adapter ports. */
public final class ReplayRuntimeModule extends AbstractModule implements AutoCloseable {
    private final ReplayRuntimeConfiguration configuration;
    private final ReplayAdapter adapter;
    private final ExecutorService runtimeExecutor;
    private final ScheduledExecutorService shutdownScheduler;
    private final Consumer<String> logger;
    private final JavaPlugin plugin;
    private final RelaySessions relaySessions;
    private volatile DefaultReplayDiagnosticsService diagnosticsService;

    public ReplayRuntimeModule(
            JavaPlugin plugin,
            ReplayRuntimeConfiguration configuration,
            ReplayAdapter adapter,
            Consumer<String> logger) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.configuration = Objects.requireNonNull(configuration, "configuration");
        this.adapter = Objects.requireNonNull(adapter, "adapter");
        this.logger = Objects.requireNonNull(logger, "logger");
        this.runtimeExecutor = newRuntimeExecutor();
        this.shutdownScheduler = newShutdownScheduler();
        this.relaySessions = new RelaySessions(relayAccess(configuration.viewer()), runtimeExecutor);
    }

    /** The relay, when a token is configured. */
    private static Optional<RelaySessions.Access> relayAccess(ReplayRuntimeConfiguration.ViewerSettings viewer) {
        return viewer.relayToken().map(token -> {
            URI address = viewer.url().orElseThrow();
            return new RelaySessions.Access(
                    new WebSocketRelayConnector(viewer.relayUrl().orElse(address), token), address);
        });
    }

    @Override
    protected void configure() {
        bind(ReplayRuntimeConfiguration.class).toInstance(configuration);
        bind(ReplayRuntimeConfiguration.PostgresSettings.class)
                .toInstance(configuration.postgresql());
        bind(ReplayRuntimeConfiguration.StorageSettings.class)
                .toInstance(configuration.storage());
        bind(ReplayRuntimeConfiguration.RecordingSettings.class)
                .toInstance(configuration.recording());
        bind(ReplayRuntimeConfiguration.PlaybackSettings.class)
                .toInstance(configuration.playback());
        bind(ReplayDiagnostics.class).in(Singleton.class);
        bind(Executor.class).toInstance(runtimeExecutor);
        bind(ReplayAdapter.class).toInstance(adapter);
        bind(ObserverPlacementService.class)
                .toInstance(new PaperObserverPlacementService(plugin));
        bind(WorldDimensions.class)
                .toInstance(new PaperWorldDimensions(plugin));
        bind(MetadataDecoder.class).in(Singleton.class);
        bind(ReplayService.class).to(DefaultReplayService.class).in(Singleton.class);
        bind(ReplayMetadataService.class).to(DefaultReplayMetadataService.class).in(Singleton.class);
        bind(ReplayEventPublisher.class).to(ReplayEventDispatcher.class).in(Singleton.class);

        install(new StorageSelectionModule(configuration.storage(), runtimeExecutor));
        install(new PostgresModule(toPostgresConfiguration()));
        install(new RecordingRuntimeModule(
                adapter,
                ReplayStorageBackend.valueOf(configuration.storage().backend().name()),
                configuration.recording().workspaceRoot(),
                configuration.recording().publishRetryWindow()));
        install(new PlaybackRuntimeModule());
        OptionalBinder.newOptionalBinder(binder(), ServerProbe.class)
                .setBinding().toInstance(new PaperServerProbe(plugin));
        OptionalBinder.newOptionalBinder(binder(), PlaybackDiagnosticsSettings.class)
                .setBinding().toInstance(configuration.playback().diagnostics());
    }

    @Provides
    @Singleton
    Clock provideClock() {
        return Clock.systemUTC();
    }

    @Provides
    @Singleton
    @Named("replay-shutdown-scheduler")
    ScheduledExecutorService provideShutdownScheduler() {
        return shutdownScheduler;
    }

    @Provides
    @Singleton
    ReplayEventDispatcher provideEventDispatcher() {
        return new ReplayEventDispatcher(runtimeExecutor, logger);
    }

    @Provides
    @Singleton
    ReplayManifestCodec provideManifestCodec() {
        return new ReplayManifestCodec();
    }

    @Provides
    @Singleton
    ArtifactIntegrityVerifier provideIntegrityVerifier() {
        return new ArtifactIntegrityVerifier();
    }

    @Provides
    @Singleton
    ReplayArtifactReader provideArtifactReader(
            dev.voldechse.replayframework.storage.ReplayStorage storage,
            ReplayManifestCodec manifestCodec,
            ArtifactIntegrityVerifier verifier,
            ReplayDiagnostics diagnostics) {
        return new ReplayArtifactReader(
                storage,
                manifestCodec,
                verifier,
                runtimeExecutor,
                configuration.playback().workDirectory(),
                diagnostics);
    }

    @Provides
    @Singleton
    ReplayArtifactPublisher provideArtifactPublisher(
            dev.voldechse.replayframework.storage.ReplayStorage storage,
            ReplayManifestCodec manifestCodec,
            ArtifactIntegrityVerifier verifier,
            ReplayDiagnostics diagnostics,
            Clock clock) {
        Path workDirectory = configuration.recording().workspaceRoot()
                .resolve("artifact-publisher")
                .normalize();
        return new ReplayArtifactPublisher(
                storage,
                manifestCodec,
                verifier,
                runtimeExecutor,
                workDirectory,
                diagnostics,
                clock);
    }

    @Provides
    @Singleton
    RecordingRecoveryService provideRecordingRecoveryService(
            LeaseRepository leaseRepository,
            ReplayRepository replayRepository,
            ReplayArtifactReader artifactReader,
            Clock clock,
            Executor executor,
            RecordingWorkspaces workspaces) {
        return new RecordingRecoveryService(
                leaseRepository, replayRepository, artifactReader, clock, executor,
                configuration.recording().publishRetryWindow(), workspaces::isSealed);
    }

    @Provides
    @Singleton
    RecordingMaintenance provideRecordingMaintenance(
            RecordingRecoveryService recovery,
            RecordingWorkspaces workspaces,
            RecordingResumption resumption,
            ReplayRepository replayRepository,
            Clock clock,
            @Named("replay-recording-scheduler") ScheduledExecutorService scheduler,
            Executor executor,
            RecordingLeaseManager leaseManager) {
        return new RecordingMaintenance(
                recovery::recoverExpired,
                workspaces,
                resumption,
                replayId -> replayRepository.find(replayId)
                        .thenApply(row -> row.map(ReplayRepository.ReplayRow::status)),
                clock,
                scheduler,
                executor,
                leaseManager.leaseTtl().dividedBy(2),
                Duration.ofMinutes(15),
                configuration.recording().keepFailedWork(),
                Duration.ofHours(1));
    }

    @Provides
    @Singleton
    DefaultReplayDiagnosticsService provideDiagnosticsService(
            ReplayArtifactReader reader,
            ReplayRepository replayRepository,
            dev.voldechse.replayframework.storage.ReplayStorage storage,
            ReplayManifestCodec manifestCodec,
            ReplayAdapter adapter,
            Clock clock,
            ReplayDiagnostics incidents) {
        ReplayRuntimeConfiguration.DiagnosticsSettings settings = configuration.diagnostics();
        ReplayRuntimeConfiguration.ViewerSettings viewer = configuration.viewer();
        Path dataDirectory = plugin.getDataFolder().toPath();
        Optional<ReportStore.Linked> store = settings.publisher() == ReplayRuntimeConfiguration.ReportPublisherType.BYTEBIN
                ? Optional.of(new ReportStore.Linked(
                        viewer.url().orElseThrow(),
                        new BytebinReportStore(settings.bytebinUrl().orElseThrow())))
                : Optional.empty();
        DefaultPacketInspectionService inspection = new DefaultPacketInspectionService(
                settings.inspector().enabled(),
                reader,
                replayRepository,
                adapter,
                configuration.playback().workDirectory().resolve("inspections"),
                runtimeExecutor);
        diagnosticsService = new DefaultReplayDiagnosticsService(
                new ReplayReportBuilder(
                        reader,
                        replayRepository,
                        storage,
                        manifestCodec,
                        configuration.playback().workDirectory().resolve("reports"),
                        "ReplayFramework " + plugin.getPluginMeta().getVersion(),
                        runtimeExecutor),
                new SessionReportCodec(clock),
                new ReportPublisher(
                        dataDirectory.resolve("diagnostics-reports"),
                        store,
                        viewer.url(),
                        runtimeExecutor,
                        clock),
                inspection,
                new DefaultRemoteInspectionService(
                        inspection, relaySessions, LifetimePolicy.withIdleTimeout(settings.inspector().idleTimeout())),
                incidents);
        return diagnosticsService;
    }

    @Provides
    @Singleton
    ReplayDiagnosticsService provideDiagnostics(DefaultReplayDiagnosticsService service) {
        return service;
    }

    @Provides
    @Singleton
    MetadataEditorService provideMetadataEditor(
            ReplayMetadataService metadata,
            MetadataRepository repository,
            MetadataRegistry registry) {
        ReplayRuntimeConfiguration.EditorSettings settings = configuration.editor();
        return new DefaultMetadataEditorService(
                settings.enabled(),
                metadata,
                repository,
                registry,
                relaySessions,
                LifetimePolicy.withIdleTimeout(settings.idleTimeout()),
                runtimeExecutor);
    }

    @Provides
    @Singleton
    DiskSegmentCache provideDiskSegmentCache(
            ReplayArtifactReader reader,
            ReplayDiagnostics diagnostics) {
        return new DiskSegmentCache(
                configuration.playback().cacheRoot(),
                configuration.playback().cacheMaxBytes(),
                reader,
                runtimeExecutor,
                diagnostics);
    }

    @Provides
    @Singleton
    SegmentCache provideSegmentCache(DiskSegmentCache cache) {
        return cache;
    }

    @Provides
    @Singleton
    ReplayIndexReader provideIndexReader() {
        return new ReplayIndexReader();
    }

    @Provides
    @Singleton
    ReplayCheckpointReader provideCheckpointReader() {
        return new ReplayCheckpointReader();
    }

    @Provides
    @Singleton
    ReplaySegmentReader provideSegmentReader() {
        return new ReplaySegmentReader();
    }

    /** Stops the bounded runtime executor; backend-specific resources are closed by the plugin. */
    @Override
    public void close() {
        // Browsers hear of the shutdown before what they read closes under them.
        relaySessions.close();
        DefaultReplayDiagnosticsService service = diagnosticsService;
        if (service != null) {
            service.close();
        }
        runtimeExecutor.shutdown();
        shutdownScheduler.shutdown();
    }

    private PostgresModule.Configuration toPostgresConfiguration() {
        ReplayRuntimeConfiguration.PostgresSettings settings = configuration.postgresql();
        return new PostgresModule.Configuration(
                settings.jdbcUrl(),
                settings.username(),
                settings.password(),
                settings.minimumIdle(),
                settings.maximumPoolSize(),
                settings.connectionTimeout(),
                settings.validationTimeout(),
                settings.idleTimeout(),
                settings.maxLifetime(),
                settings.socketTimeout(),
                settings.statementTimeout(),
                settings.databaseParallelism(),
                settings.databaseQueueCapacity());
    }

    private static ExecutorService newRuntimeExecutor() {
        ThreadFactory factory = Thread.ofPlatform().name("replay-runtime-", 0).factory();
        return new ThreadPoolExecutor(
                4,
                8,
                30L,
                TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(512),
                factory,
                new ThreadPoolExecutor.AbortPolicy());
    }

    private static ScheduledExecutorService newShutdownScheduler() {
        ThreadFactory factory = Thread.ofPlatform().name("replay-shutdown-", 0).factory();
        return java.util.concurrent.Executors.newSingleThreadScheduledExecutor(factory);
    }
}
