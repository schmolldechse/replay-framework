package dev.voldechse.replayframework.runtime.di;

import com.google.inject.AbstractModule;
import com.google.inject.Provides;
import com.google.inject.Singleton;
import com.google.inject.multibindings.OptionalBinder;
import dev.voldechse.replayframework.adapter.ReplayAdapter;
import dev.voldechse.replayframework.api.diagnostics.ReplayDiagnosticsService;
import dev.voldechse.replayframework.api.event.ReplayEventPublisher;
import dev.voldechse.replayframework.api.failure.ReplayStorageException;
import dev.voldechse.replayframework.api.metadata.ReplayMetadataService;
import dev.voldechse.replayframework.api.metadata.editor.MetadataEditorService;
import dev.voldechse.replayframework.api.replay.ReplayService;
import dev.voldechse.replayframework.core.artifact.ArtifactIntegrityVerifier;
import dev.voldechse.replayframework.core.artifact.ReplayArtifactPublisher;
import dev.voldechse.replayframework.core.artifact.ReplayArtifactReader;
import dev.voldechse.replayframework.core.artifact.ReplayStores;
import dev.voldechse.replayframework.core.diagnostics.ReplayDiagnostics;
import dev.voldechse.replayframework.core.diagnostics.ServerProbe;
import dev.voldechse.replayframework.core.event.ReplayEventDispatcher;
import dev.voldechse.replayframework.core.inspect.DefaultPacketInspectionService;
import dev.voldechse.replayframework.core.inspect.remote.DefaultRemoteInspectionService;
import dev.voldechse.replayframework.core.metadata.DefaultReplayMetadataService;
import dev.voldechse.replayframework.core.metadata.MetadataDecoder;
import dev.voldechse.replayframework.core.metadata.MetadataRegistry;
import dev.voldechse.replayframework.core.metadata.edit.DefaultMetadataEditorService;
import dev.voldechse.replayframework.core.playback.PlaybackRuntimeModule;
import dev.voldechse.replayframework.core.playback.metrics.PlaybackDiagnosticsSettings;
import dev.voldechse.replayframework.core.playback.session.PlaybackCoordinator;
import dev.voldechse.replayframework.core.playback.viewer.ObserverPlacementService;
import dev.voldechse.replayframework.core.port.LeaseRepository;
import dev.voldechse.replayframework.core.port.MetadataRepository;
import dev.voldechse.replayframework.core.port.ReplayRepository;
import dev.voldechse.replayframework.core.reading.ReplayOpener;
import dev.voldechse.replayframework.core.reading.cache.DiskSegmentCache;
import dev.voldechse.replayframework.core.reading.cache.SegmentCache;
import dev.voldechse.replayframework.core.reading.track.TrackOpener;
import dev.voldechse.replayframework.core.recording.RecordingRuntimeModule;
import dev.voldechse.replayframework.core.recording.publication.RecordingResumption;
import dev.voldechse.replayframework.core.recording.publication.RecordingWorkspaces;
import dev.voldechse.replayframework.core.recording.recovery.RecordingMaintenance;
import dev.voldechse.replayframework.core.recording.recovery.RecordingRecoveryService;
import dev.voldechse.replayframework.core.recording.session.RecordingLeaseManager;
import dev.voldechse.replayframework.core.recording.track.WorldDimensions;
import dev.voldechse.replayframework.core.remote.LifetimePolicy;
import dev.voldechse.replayframework.core.remote.RelaySessions;
import dev.voldechse.replayframework.core.remote.WebSocketRelayConnector;
import dev.voldechse.replayframework.core.replay.DefaultReplayService;
import dev.voldechse.replayframework.core.replay.removal.LocalReplays;
import dev.voldechse.replayframework.core.replay.removal.ReplayRemoval;
import dev.voldechse.replayframework.core.report.BytebinReportStore;
import dev.voldechse.replayframework.core.report.DefaultReplayDiagnosticsService;
import dev.voldechse.replayframework.core.report.ReplayReportBuilder;
import dev.voldechse.replayframework.core.report.ReportPublisher;
import dev.voldechse.replayframework.core.report.ReportStore;
import dev.voldechse.replayframework.core.report.SessionReportCodec;
import dev.voldechse.replayframework.database.postgresql.PostgresModule;
import dev.voldechse.replayframework.database.postgresql.connection.ConnectionSettings;
import dev.voldechse.replayframework.database.postgresql.connection.Database;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpointReader;
import dev.voldechse.replayframework.format.index.ReplayIndexReader;
import dev.voldechse.replayframework.format.manifest.ReplayManifestCodec;
import dev.voldechse.replayframework.format.segment.ReplaySegmentReader;
import dev.voldechse.replayframework.runtime.config.ConfigurationException;
import dev.voldechse.replayframework.runtime.config.ReplayRuntimeConfiguration;
import dev.voldechse.replayframework.runtime.server.PaperObserverPlacementService;
import dev.voldechse.replayframework.runtime.server.PaperServerProbe;
import dev.voldechse.replayframework.runtime.server.PaperWorldDimensions;
import dev.voldechse.replayframework.runtime.storage.StorageProviders;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.function.Consumer;
import org.bukkit.plugin.java.JavaPlugin;

/** Main runtime composition root for storage, database, core and adapter ports. */
public final class ReplayRuntimeModule extends AbstractModule implements AutoCloseable {
    /** How often workspaces and what is kept of deleted replays are cleaned up. */
    public static final Duration UPKEEP_INTERVAL = Duration.ofMinutes(15);

    private final ReplayRuntimeConfiguration configuration;
    private final ReplayAdapter adapter;
    private final ExecutorService runtimeExecutor;
    private final Consumer<String> logger;
    private final JavaPlugin plugin;
    private final RelaySessions relaySessions;
    private final ReplayStores stores;
    private final Database database;
    private volatile DefaultReplayDiagnosticsService diagnosticsService;

    /**
     * Opens the stores and the database.
     *
     * @throws ConfigurationException when the settings of a store do not fit together
     * @throws ReplayStorageException when the database cannot be reached
     */
    public ReplayRuntimeModule(
            JavaPlugin plugin,
            ReplayRuntimeConfiguration configuration,
            ReplayAdapter adapter,
            Consumer<String> logger) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.configuration = Objects.requireNonNull(configuration, "configuration");
        this.adapter = Objects.requireNonNull(adapter, "adapter");
        this.logger = Objects.requireNonNull(logger, "logger");
        this.stores = StorageProviders.open(configuration.storage(), plugin.getDataFolder().toPath());
        try {
            this.database = Database.open(connectionSettings());
        } catch (RuntimeException failure) {
            closeStores();
            throw failure;
        }
        this.runtimeExecutor = newRuntimeExecutor();
        this.relaySessions = new RelaySessions(
                relayAccess(configuration.viewer(), plugin.getDataFolder().toPath()), runtimeExecutor);
    }

    /** The relay, when a token is configured. */
    private static Optional<RelaySessions.Access> relayAccess(
            ReplayRuntimeConfiguration.ViewerSettings viewer, Path dataDirectory) {
        return viewer.relayToken().map(token -> {
            URI address = viewer.url().orElseThrow();
            return new RelaySessions.Access(
                    new WebSocketRelayConnector(viewer.relayUrl().orElse(address), token.read(dataDirectory)), address);
        });
    }

    @Override
    protected void configure() {
        bind(ReplayRuntimeConfiguration.class).toInstance(configuration);
        bind(ReplayRuntimeConfiguration.PostgresSettings.class)
                .toInstance(configuration.postgresql());
        bind(ReplayStores.class).toInstance(stores);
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

        install(new PostgresModule(database));
        install(new RecordingRuntimeModule(
                adapter,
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
            ReplayRepository catalog,
            ReplayManifestCodec manifestCodec,
            ArtifactIntegrityVerifier verifier,
            ReplayDiagnostics diagnostics) {
        return new ReplayArtifactReader(
                stores,
                catalog,
                manifestCodec,
                verifier,
                configuration.playback().workDirectory(),
                diagnostics);
    }

    @Provides
    @Singleton
    ReplayArtifactPublisher provideArtifactPublisher(
            ReplayManifestCodec manifestCodec,
            ArtifactIntegrityVerifier verifier,
            ReplayDiagnostics diagnostics,
            Clock clock) {
        Path workDirectory = configuration.recording().workspaceRoot()
                .resolve("artifact-publisher")
                .normalize();
        return new ReplayArtifactPublisher(
                manifestCodec,
                verifier,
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
            RecordingWorkspaces workspaces) {
        return new RecordingRecoveryService(
                leaseRepository, replayRepository, artifactReader, clock,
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
            RecordingLeaseManager leaseManager) {
        return new RecordingMaintenance(
                recovery::recoverExpired,
                workspaces,
                resumption,
                replayId -> replayRepository.find(replayId).map(ReplayRepository.ReplayRow::status),
                clock,
                leaseManager.leaseTtl().dividedBy(2),
                UPKEEP_INTERVAL,
                configuration.recording().keepFailedWork());
    }

    /** Everything this server keeps of replays. It is removed when a replay is deleted. */
    @Provides
    @Singleton
    LocalReplays provideLocalReplays(
            PlaybackCoordinator playbacks,
            DefaultPacketInspectionService inspections,
            ReplayOpener opener,
            DiskSegmentCache segmentCache,
            ReportPublisher reports,
            RecordingWorkspaces workspaces,
            ReplayRepository catalog,
            Clock clock) {
        return new LocalReplays(
                // What reads files comes before the files.
                List.of(playbacks, relaySessions, inspections, opener, segmentCache, reports, workspaces),
                replayId -> catalog.find(replayId).map(ReplayRepository.ReplayRow::status),
                clock,
                Duration.ofHours(1));
    }

    @Provides
    @Singleton
    ReplayRemoval provideReplayRemoval(
            ReplayRepository catalog,
            LocalReplays local,
            ReplayEventDispatcher events,
            Clock clock) {
        return new ReplayRemoval(catalog, stores, local, events::publish, clock);
    }

    @Provides
    @Singleton
    ReplayOpener provideReplayOpener(
            ReplayArtifactReader artifacts,
            SegmentCache segmentCache,
            ReplayIndexReader indexReader,
            ReplayCheckpointReader checkpointReader,
            ReplaySegmentReader segmentReader,
            ReplayAdapter adapter) {
        return new ReplayOpener(
                artifacts,
                new TrackOpener(artifacts, segmentCache, indexReader, checkpointReader, segmentReader),
                adapter);
    }

    @Provides
    @Singleton
    DefaultPacketInspectionService providePacketInspection(
            ReplayOpener opener, ReplayArtifactReader artifacts, ReplayAdapter adapter) {
        return new DefaultPacketInspectionService(
                configuration.diagnostics().inspector().enabled(),
                opener,
                artifacts,
                adapter,
                runtimeExecutor);
    }

    @Provides
    @Singleton
    ReportPublisher provideReportPublisher(Clock clock) {
        ReplayRuntimeConfiguration.DiagnosticsSettings settings = configuration.diagnostics();
        ReplayRuntimeConfiguration.ViewerSettings viewer = configuration.viewer();
        Optional<ReportStore.Linked> store = settings.publisher() == ReplayRuntimeConfiguration.ReportPublisherType.BYTEBIN
                ? Optional.of(new ReportStore.Linked(
                        viewer.url().orElseThrow(),
                        new BytebinReportStore(settings.bytebinUrl().orElseThrow())))
                : Optional.empty();
        return new ReportPublisher(
                plugin.getDataFolder().toPath().resolve("diagnostics-reports"), store, viewer.url(), clock);
    }

    @Provides
    @Singleton
    DefaultReplayDiagnosticsService provideDiagnosticsService(
            ReplayArtifactReader reader,
            ReplayManifestCodec manifestCodec,
            DefaultPacketInspectionService inspection,
            ReportPublisher publisher,
            Clock clock,
            ReplayDiagnostics incidents) {
        diagnosticsService = new DefaultReplayDiagnosticsService(
                new ReplayReportBuilder(
                        reader,
                        manifestCodec,
                        configuration.playback().workDirectory().resolve("reports"),
                        "ReplayFramework " + plugin.getPluginMeta().getVersion()),
                new SessionReportCodec(clock),
                publisher,
                inspection,
                new DefaultRemoteInspectionService(
                        inspection,
                        relaySessions,
                        LifetimePolicy.withIdleTimeout(configuration.diagnostics().inspector().idleTimeout())),
                incidents,
                runtimeExecutor);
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

    /** Closes everything the module opened. For a start that failed before a runtime took it over. */
    public void discard() {
        close();
        closeStores();
        database.close();
    }

    private void closeStores() {
        try {
            stores.close();
        } catch (IOException failure) {
            logger.accept("Replay Framework could not close its stores: " + failure.getMessage());
        }
    }

    @Override
    public void close() {
        // Browsers hear of the shutdown before what they read closes under them.
        relaySessions.close();
        DefaultReplayDiagnosticsService service = diagnosticsService;
        if (service != null) {
            service.close();
        }
        runtimeExecutor.shutdown();
    }

    private ConnectionSettings connectionSettings() {
        ReplayRuntimeConfiguration.PostgresSettings settings = configuration.postgresql();
        return new ConnectionSettings(
                settings.jdbcUrl(),
                settings.username(),
                settings.password().read(plugin.getDataFolder().toPath()),
                settings.minimumIdle(),
                settings.maximumPoolSize(),
                settings.connectionTimeout(),
                settings.validationTimeout(),
                settings.idleTimeout(),
                settings.maxLifetime(),
                settings.socketTimeout(),
                settings.statementTimeout());
    }

    /**
     * One virtual thread per task. The resources that need a bound bring their own (the database
     * pool, the SFTP connection permits, the S3 client), so a slow backend cannot keep unrelated
     * work from running and no task is rejected while the runtime is open.
     */
    private static ExecutorService newRuntimeExecutor() {
        ThreadFactory factory = Thread.ofVirtual().name("replay-runtime-", 0).factory();
        return java.util.concurrent.Executors.newThreadPerTaskExecutor(factory);
    }
}
