package dev.voldechse.replayframework.core.recording;

import dev.voldechse.replayframework.api.ReplayDefaults;
import dev.voldechse.replayframework.api.recording.RecordingOptions;
import dev.voldechse.replayframework.api.recording.ReplayBudget;
import dev.voldechse.replayframework.api.playback.PlaybackBufferOptions;
import dev.voldechse.replayframework.api.replay.ReplayStateException;
import dev.voldechse.replayframework.adapter.AdapterDescriptor;
import dev.voldechse.replayframework.adapter.CaptureBridge;
import dev.voldechse.replayframework.adapter.CheckpointEncoder;
import dev.voldechse.replayframework.adapter.PacketDescriptor;
import dev.voldechse.replayframework.adapter.PacketDisposition;
import dev.voldechse.replayframework.adapter.PacketRegistry;
import dev.voldechse.replayframework.adapter.PlaybackBridge;
import dev.voldechse.replayframework.adapter.ReplayAdapter;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.query.ReplayPage;
import dev.voldechse.replayframework.api.query.ReplayQuery;
import dev.voldechse.replayframework.api.recording.CapturePolicy;
import dev.voldechse.replayframework.api.recording.MarkResult;
import dev.voldechse.replayframework.api.recording.RecordingRequest;
import dev.voldechse.replayframework.api.recording.RecordingScope;
import dev.voldechse.replayframework.api.recording.RecordingSession;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.api.recording.ReplayCompletionReason;
import dev.voldechse.replayframework.api.failure.ReplayFailureCode;
import dev.voldechse.replayframework.api.replay.ReplayStorageBackend;
import dev.voldechse.replayframework.core.artifact.ArtifactIntegrityVerifier;
import dev.voldechse.replayframework.core.artifact.ReplayArtifactPublisher;
import dev.voldechse.replayframework.core.artifact.ReplayArtifactReader;
import dev.voldechse.replayframework.core.diagnostics.ReplayDiagnostics;
import dev.voldechse.replayframework.core.port.LeaseRepository;
import dev.voldechse.replayframework.core.port.ReplayRepository;
import dev.voldechse.replayframework.format.PacketPhase;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpoint;
import dev.voldechse.replayframework.format.index.ReplayIndex;
import dev.voldechse.replayframework.format.index.SeekPoint;
import dev.voldechse.replayframework.format.index.SegmentWindow;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.manifest.ReplayManifestCodec;
import dev.voldechse.replayframework.storage.ArtifactKey;
import dev.voldechse.replayframework.storage.local.LocalReplayStorage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ReplayFinalizerTest {

    private static final ReplayDefaults DEFAULTS = new ReplayDefaults(
            ReplayBudget.builder().maxSegmentBytes(64L).build(),
            RecordingOptions.defaults(),
            PlaybackBufferOptions.builder().build());

    @Test
    void publishesManifestBeforeCatalogAvailable(@TempDir Path temporaryDirectory) throws Exception {
        FinalizerFixture fixture = new FinalizerFixture(temporaryDirectory);
        try {
            RecordingSession session = fixture.start();
            RecordingSession completed = session.stop().toCompletableFuture().join();

            assertEquals(RecordingStatus.AVAILABLE,
                    session.completion().toCompletableFuture().join().finalStatus());
            assertEquals(0, fixture.diagnostics.retainedRecordingCount());
            DefaultRecordingSession finished = (DefaultRecordingSession) completed;
            fixture.coordinator.sessionUpdated(finished);
            assertEquals(0, fixture.diagnostics.retainedRecordingCount());
            assertTrue(finished.sealedArtifacts().isEmpty());
            assertThrows(IllegalStateException.class, finished::initialCheckpoint);
            assertEquals(
                    RecordingStatus.AVAILABLE,
                    completed.status(),
                    completed.failureCode() + " / " + completed.failureDescription()
                            + " / transitions=" + fixture.repository.transitions);
            assertEquals(RecordingStatus.AVAILABLE, fixture.repository.row().status());
            assertEquals(ReplayCompletionReason.MANUAL,
                    fixture.repository.row().completionReason().orElseThrow());
            assertTrue(fixture.storage.exists(
                    fixture.replayId,
                    ArtifactKey.of("manifest.json")).toCompletableFuture().join());
            assertEquals(List.of(
                    RecordingStatus.RECORDING,
                    RecordingStatus.FINALIZING,
                    RecordingStatus.AVAILABLE), fixture.repository.transitions);
            assertTrue(fixture.storage.exists(
                    fixture.replayId,
                    ArtifactKey.of("tracks/0/index.bin")).toCompletableFuture().join());
            assertTrue(fixture.storage.exists(
                    fixture.replayId,
                    ArtifactKey.of("diagnostics.json")).toCompletableFuture().join());
            assertTrue(fixture.cleanedWorkspaces.contains(fixture.workspace));
            assertFalse(Files.exists(fixture.workspace));
        } finally {
            fixture.close();
        }
    }

    private record Kill(String weapon) {
    }

    @Test
    void writesTheMarkersOfARecordingWhenItEnds(@TempDir Path temporaryDirectory) throws Exception {
        FinalizerFixture fixture = new FinalizerFixture(temporaryDirectory);
        try {
            RecordingSession session = fixture.start();
            var kill = dev.voldechse.replayframework.api.marker.MarkerKey.of(
                    net.kyori.adventure.key.Key.key("test", "kill"), Kill.class);

            assertEquals(MarkResult.KEPT, session.mark(kill, new Kill("bow"), "<red>"));
            assertEquals(MarkResult.KEPT, session.mark());
            RecordingSession completed = session.stop().toCompletableFuture().join();

            assertEquals(RecordingStatus.AVAILABLE, completed.status());
            assertEquals(2, fixture.writtenMarkers.size());
            assertEquals(Optional.of(new Kill("bow")), fixture.writtenMarkers.getFirst().data(kill));
            assertEquals(Optional.of("<red>"), fixture.writtenMarkers.getFirst().style());
            assertEquals(MarkResult.NOT_RECORDING, session.mark(), "a finished recording takes no marker");
        } finally {
            fixture.close();
        }
    }

    @Test
    void aFailedMarkerWriteIsRepeatedUntilItSucceeds(@TempDir Path temporaryDirectory) throws Exception {
        FinalizerFixture fixture = new FinalizerFixture(temporaryDirectory);
        try {
            fixture.markerWriteFailures.set(2);
            RecordingSession session = fixture.start();
            assertEquals(MarkResult.KEPT, session.mark());

            assertEquals(RecordingStatus.AVAILABLE, session.stop().toCompletableFuture().join().status());
            assertEquals(1, fixture.writtenMarkers.size(), "the markers are written once, by the attempt that worked");
        } finally {
            fixture.close();
        }
    }

    @Test
    void storesMarkersWhileTheRecordingRuns(@TempDir Path temporaryDirectory) throws Exception {
        FinalizerFixture fixture = new FinalizerFixture(temporaryDirectory);
        try {
            fixture.markerWriteFailures.set(1);
            RecordingSession session = fixture.start();
            assertEquals(MarkResult.KEPT, session.mark());

            long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
            while (fixture.writtenMarkers.isEmpty() && System.nanoTime() < deadline) {
                Thread.sleep(5);
            }
            assertEquals(1, fixture.writtenMarkers.size(), "a failed write is repeated without another marker");
            assertEquals(1, fixture.diagnostics.recordingIncidents().markerWriteRetries());
            assertEquals(RecordingStatus.RECORDING, session.status());

            session.mark();
            assertEquals(2, fixture.writtenMarkers.size());
        } finally {
            fixture.close();
        }
    }

    @Test
    void keepsNoMoreMarkersThanAReplayAllows(@TempDir Path temporaryDirectory) throws Exception {
        FinalizerFixture fixture = new FinalizerFixture(temporaryDirectory);
        try {
            RecordingSession session = fixture.start();
            for (int index = 0; index < dev.voldechse.replayframework.api.marker.ReplayMarkers.MAX_MARKERS; index++) {
                assertEquals(MarkResult.KEPT, session.mark());
            }
            assertEquals(MarkResult.LIMIT_REACHED, session.mark());
            session.stop().toCompletableFuture().join();
            assertEquals(dev.voldechse.replayframework.api.marker.ReplayMarkers.MAX_MARKERS,
                    fixture.writtenMarkers.size());
        } finally {
            fixture.close();
        }
    }

    @Test
    void acceptsATrackThatOnlyCheckpointsContain() {
        ReplayFinalizer.validateIndex(ReplayIndex.of(List.of(
                new SeekPoint(0L, 0, 0, 0L, true),
                new SeekPoint(30_000_000_000L, 1, 0, 0L, false),
                new SeekPoint(60_000_000_000L, 2, 0, 0L, true)), List.of()), 0);
    }

    @Test
    void rejectsAnIndexWhoseSegmentsAreNotTheTracksSegments() {
        ReplayIndex index = ReplayIndex.of(
                List.of(new SeekPoint(0L, 0, 0, 0L, true)),
                List.of(new SegmentWindow(0L, 10L, 2L)));
        assertThrows(ReplayFinalizer.ArtifactValidationException.class,
                () -> ReplayFinalizer.validateIndex(index, 0));
        assertThrows(ReplayFinalizer.ArtifactValidationException.class,
                () -> ReplayFinalizer.validateIndex(index, 2));
        ReplayFinalizer.validateIndex(index, 1);
    }

    @Test
    void rejectsAnIndexThatDoesNotStartAtTheBeginning() {
        assertThrows(ReplayFinalizer.ArtifactValidationException.class,
                () -> ReplayFinalizer.validateIndex(ReplayIndex.of(
                        List.of(new SeekPoint(5L, 0, 0, 0L, true)), List.of()), 0));
    }

    @Test
    void aDatabaseOutageDuringPublicationIsRetriedWithoutFailingTheRecording(
            @TempDir Path temporaryDirectory) throws Exception {
        FinalizerFixture fixture = new FinalizerFixture(temporaryDirectory);
        try {
            fixture.repository.availableFailures.set(3);
            RecordingSession session = fixture.start();

            RecordingSession completed = session.stop().toCompletableFuture().join();

            assertEquals(RecordingStatus.AVAILABLE, completed.status());
            assertEquals(RecordingStatus.AVAILABLE, fixture.repository.row().status());
            assertEquals(List.of(
                    RecordingStatus.RECORDING,
                    RecordingStatus.FINALIZING,
                    RecordingStatus.AVAILABLE), fixture.repository.transitions);
            assertFalse(Files.exists(fixture.workspace));
        } finally {
            fixture.close();
        }
    }

    @Test
    void threeFailedUploadsAreRetriedUntilTheReplayIsAvailable(@TempDir Path temporaryDirectory)
            throws Exception {
        FinalizerFixture fixture = new FinalizerFixture(temporaryDirectory);
        try {
            fixture.stageFailures.set(3);
            RecordingSession session = fixture.start();

            RecordingSession completed = session.stop().toCompletableFuture().join();

            assertEquals(RecordingStatus.AVAILABLE, completed.status());
            assertEquals(4, fixture.stages.get(), "three failed attempts and the one that worked");
            assertTrue(fixture.storage.exists(
                    fixture.replayId,
                    ArtifactKey.of("manifest.json")).toCompletableFuture().join());
            assertFalse(Files.exists(fixture.workspace));
        } finally {
            fixture.close();
        }
    }

    @Test
    void aCrashBetweenUploadAndCatalogTransitionIsRepairedWithoutUploadingAgain(
            @TempDir Path temporaryDirectory) throws Exception {
        FinalizerFixture fixture = new FinalizerFixture(temporaryDirectory);
        try {
            fixture.repository.availableFailures.set(1);
            // The server goes down right after the upload, before the catalog says AVAILABLE.
            fixture.repository.onAvailableFailure = fixture.finalizer::suspend;
            RecordingSession session = fixture.start();
            session.stop().toCompletableFuture().handle((ignored, failure) -> null).join();

            assertTrue(fixture.storage.exists(
                    fixture.replayId,
                    ArtifactKey.of("manifest.json")).toCompletableFuture().join());
            assertEquals(RecordingStatus.FINALIZING, fixture.repository.row().status());
            assertEquals(1, fixture.stages.get());

            fixture.leaseManager.release(fixture.replayId).toCompletableFuture().join();
            assertTrue(fixture.newFinalizer(Duration.ofHours(1))
                    .resume(fixture.replayId, fixture.workspace).toCompletableFuture().join());

            assertEquals(RecordingStatus.AVAILABLE, fixture.repository.row().status());
            assertEquals(1, fixture.stages.get(), "the published replay is not uploaded again");
            assertFalse(Files.exists(fixture.workspace));
        } finally {
            fixture.close();
        }
    }

    @Test
    void anEndedRetryWindowFailsTheRecordingAndKeepsItsWorkspace(
            @TempDir Path temporaryDirectory) throws Exception {
        FinalizerFixture fixture = new FinalizerFixture(temporaryDirectory, Duration.ZERO);
        try {
            fixture.repository.availableFailures.set(1000);
            RecordingSession session = fixture.start();

            RecordingSession completed = session.stop().toCompletableFuture().join();

            assertEquals(RecordingStatus.FAILED, completed.status());
            assertEquals(ReplayFailureCode.DATABASE_ERROR, completed.failureCode().orElseThrow());
            assertEquals(ReplayFailureCode.DATABASE_ERROR,
                    session.completion().toCompletableFuture().join().failureCode().orElseThrow());
            assertEquals(RecordingStatus.FAILED, fixture.repository.row().status());
            assertTrue(Files.isRegularFile(fixture.workspace.resolve("sealed.json")));
            assertTrue(fixture.cleanedWorkspaces.isEmpty());
        } finally {
            fixture.close();
        }
    }

    @Test
    void aSealedRecordingIsPublishedAfterTheServerRestarts(@TempDir Path temporaryDirectory)
            throws Exception {
        FinalizerFixture fixture = new FinalizerFixture(temporaryDirectory);
        try {
            RecordingSession session = fixture.start();
            session.mark();
            fixture.finalizer.suspend();
            session.stop().toCompletableFuture().handle((ignored, failure) -> null).join();

            assertTrue(Files.isRegularFile(fixture.workspace.resolve("sealed.json")));
            assertEquals(RecordingStatus.RECORDING, fixture.repository.row().status());
            assertFalse(fixture.storage.exists(
                    fixture.replayId,
                    ArtifactKey.of("manifest.json")).toCompletableFuture().join());

            // The restarted server has no lease of its own yet.
            fixture.leaseManager.release(fixture.replayId).toCompletableFuture().join();
            ReplayFinalizer restarted = fixture.newFinalizer(Duration.ofHours(1));
            assertTrue(restarted.resume(fixture.replayId, fixture.workspace)
                    .toCompletableFuture().join());

            assertEquals(RecordingStatus.AVAILABLE, fixture.repository.row().status());
            assertTrue(fixture.storage.exists(
                    fixture.replayId,
                    ArtifactKey.of("manifest.json")).toCompletableFuture().join());
            assertEquals(1, fixture.writtenMarkers.size());
            assertFalse(Files.exists(fixture.workspace));
        } finally {
            fixture.close();
        }
    }

    @Test
    void aWorkspaceWithoutASealHasNothingToResume(@TempDir Path temporaryDirectory) throws Exception {
        FinalizerFixture fixture = new FinalizerFixture(temporaryDirectory);
        try {
            assertFalse(fixture.finalizer.resume(ReplayId.random(), temporaryDirectory)
                    .toCompletableFuture().join());
        } finally {
            fixture.close();
        }
    }

    @Test
    void recoveryFailsExpiredActiveRowsWithoutPromotingThem(@TempDir Path temporaryDirectory) {
        RecoveryLeaseFixture leases = new RecoveryLeaseFixture();
        RecoveryCatalogFixture catalog = new RecoveryCatalogFixture();
        ReplayId initializing = ReplayId.parse("55555555-5555-5555-5555-555555555551");
        ReplayId recording = ReplayId.parse("55555555-5555-5555-5555-555555555552");
        ReplayId finalizing = ReplayId.parse("55555555-5555-5555-5555-555555555553");
        ReplayId available = ReplayId.parse("55555555-5555-5555-5555-555555555554");
        ReplayId missing = ReplayId.parse("55555555-5555-5555-5555-555555555555");
        leases.rows.add(lease(initializing));
        leases.rows.add(lease(recording));
        leases.rows.add(lease(finalizing));
        leases.rows.add(lease(available));
        leases.rows.add(lease(missing));
        catalog.rows.put(initializing, row(initializing, RecordingStatus.INITIALIZING));
        catalog.rows.put(recording, row(recording, RecordingStatus.RECORDING));
        catalog.rows.put(finalizing, row(finalizing, RecordingStatus.FINALIZING));
        catalog.rows.put(available, row(available, RecordingStatus.AVAILABLE));

        LocalReplayStorage storage = new LocalReplayStorage(
                temporaryDirectory.resolve("recovery-storage"), Runnable::run);
        ReplayArtifactReader reader = new ReplayArtifactReader(
                storage,
                new ReplayManifestCodec(),
                new ArtifactIntegrityVerifier(),
                Runnable::run,
                temporaryDirectory.resolve("reader-work"));
        RecordingRecoveryService.RecoveryReport report = new RecordingRecoveryService(
                leases,
                catalog,
                reader,
                Clock.fixed(Instant.parse("2026-08-25T10:00:00Z"), ZoneOffset.UTC),
                Runnable::run,
                Duration.ofMinutes(30),
                id -> false)
                .recoverExpired(Instant.parse("2026-08-25T10:00:00Z"))
                .toCompletableFuture()
                .join();

        assertEquals(5, report.expiredLeases());
        assertEquals(3, report.failedRecordings());
        assertEquals(1, report.alreadyTerminal());
        assertEquals(0, report.publishedManifestDiagnostics());
        assertEquals(3, catalog.failureTransitions.size());
        assertTrue(catalog.failureTransitions.stream()
                .allMatch(command -> command.failure().orElseThrow().code() == ReplayFailureCode.SERVER_CRASH));
        assertEquals(5, leases.released.size());
        assertEquals(List.of(initializing, recording, finalizing), report.failed());
    }

    @Test
    void recoveryLeavesAFinalizingRowAlonePublishingStillHasTime(@TempDir Path temporaryDirectory) {
        RecoveryLeaseFixture leases = new RecoveryLeaseFixture();
        RecoveryCatalogFixture catalog = new RecoveryCatalogFixture();
        ReplayId finalizing = ReplayId.parse("55555555-5555-5555-5555-555555555553");
        leases.rows.add(lease(finalizing));
        catalog.rows.put(finalizing, row(finalizing, RecordingStatus.FINALIZING));
        LocalReplayStorage storage = new LocalReplayStorage(
                temporaryDirectory.resolve("recovery-storage"), Runnable::run);
        ReplayArtifactReader reader = new ReplayArtifactReader(
                storage,
                new ReplayManifestCodec(),
                new ArtifactIntegrityVerifier(),
                Runnable::run,
                temporaryDirectory.resolve("reader-work"));

        RecordingRecoveryService.RecoveryReport report = new RecordingRecoveryService(
                leases,
                catalog,
                reader,
                Clock.fixed(Instant.parse("2026-08-25T10:00:00Z"), ZoneOffset.UTC),
                Runnable::run,
                Duration.ofHours(2),
                id -> false)
                .recoverExpired(Instant.parse("2026-08-25T10:00:00Z"))
                .toCompletableFuture()
                .join();

        assertEquals(0, report.failedRecordings());
        assertTrue(catalog.failureTransitions.isEmpty());
        assertTrue(leases.released.isEmpty(), "the lease row dates how long the publication has waited");
    }

    @Test
    void recoveryLeavesALocallySealedRecordingToItsPublication(@TempDir Path temporaryDirectory) {
        RecoveryLeaseFixture leases = new RecoveryLeaseFixture();
        RecoveryCatalogFixture catalog = new RecoveryCatalogFixture();
        ReplayId sealed = ReplayId.parse("55555555-5555-5555-5555-555555555554");
        leases.rows.add(lease(sealed));
        catalog.rows.put(sealed, row(sealed, RecordingStatus.RECORDING));
        LocalReplayStorage storage = new LocalReplayStorage(
                temporaryDirectory.resolve("recovery-storage"), Runnable::run);
        ReplayArtifactReader reader = new ReplayArtifactReader(
                storage,
                new ReplayManifestCodec(),
                new ArtifactIntegrityVerifier(),
                Runnable::run,
                temporaryDirectory.resolve("reader-work"));

        RecordingRecoveryService.RecoveryReport report = new RecordingRecoveryService(
                leases,
                catalog,
                reader,
                Clock.fixed(Instant.parse("2026-08-25T10:00:00Z"), ZoneOffset.UTC),
                Runnable::run,
                Duration.ofSeconds(1),
                sealed::equals)
                .recoverExpired(Instant.parse("2026-08-25T10:00:00Z"))
                .toCompletableFuture()
                .join();

        assertEquals(0, report.failedRecordings());
        assertTrue(catalog.failureTransitions.isEmpty());
        assertTrue(leases.released.isEmpty());
    }

    @Test
    void leaseAcquireHeartbeatAndReleaseUseRuntimeIdentity() throws Exception {
        LeaseFixture repository = new LeaseFixture();
        ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
        UUID runtimeInstanceId = UUID.fromString("22222222-2222-2222-2222-222222222222");
        RecordingLeaseManager manager = new RecordingLeaseManager(
                repository,
                Clock.fixed(Instant.parse("2026-08-25T10:00:00Z"), ZoneOffset.UTC),
                Duration.ofSeconds(30),
                Duration.ofMillis(1),
                scheduler,
                Runnable::run,
                runtimeInstanceId);
        ReplayId replayId = ReplayId.parse("11111111-1111-1111-1111-111111111111");

        try {
            manager.acquire(replayId, (ignored, failure) -> {
            }).toCompletableFuture().join();
            assertTrue(repository.renewCalled.await(1, TimeUnit.SECONDS));
            repository.renewResult.complete(true);
            manager.release(replayId).toCompletableFuture().join();

            assertEquals(runtimeInstanceId, repository.acquireCommands.getFirst().runtimeInstanceId());
            assertEquals(runtimeInstanceId, repository.renewCommands.getFirst().runtimeInstanceId());
            assertEquals(runtimeInstanceId, repository.releasedRuntimeIds.getFirst());
        } finally {
            manager.close();
            scheduler.shutdownNow();
        }
    }

    private static final class LeaseFixture implements LeaseRepository {
        private final List<LeaseAcquire> acquireCommands = new CopyOnWriteArrayList<>();
        private final List<LeaseRenew> renewCommands = new CopyOnWriteArrayList<>();
        private final List<UUID> releasedRuntimeIds = new CopyOnWriteArrayList<>();
        private final CompletableFuture<Boolean> renewResult = new CompletableFuture<>();
        private final CountDownLatch renewCalled = new CountDownLatch(1);

        @Override
        public CompletionStage<LeaseRow> acquire(LeaseAcquire command) {
            acquireCommands.add(command);
            return CompletableFuture.completedFuture(new LeaseRow(
                    command.replayId(),
                    command.runtimeInstanceId(),
                    command.acquiredAt(),
                    command.heartbeatAt(),
                    command.expiresAt(),
                    0L));
        }

        @Override
        public CompletionStage<Boolean> renew(LeaseRenew command) {
            renewCommands.add(command);
            renewCalled.countDown();
            return renewResult;
        }

        @Override
        public CompletionStage<Boolean> release(ReplayId replayId, UUID runtimeInstanceId) {
            releasedRuntimeIds.add(runtimeInstanceId);
            return CompletableFuture.completedFuture(true);
        }

        @Override
        public CompletionStage<List<LeaseRow>> findExpired(Instant now) {
            return CompletableFuture.completedFuture(List.of());
        }
    }

    private static void deleteRecursively(Path path) {
        try (var paths = Files.walk(path)) {
            paths.sorted(java.util.Comparator.reverseOrder()).forEach(file -> {
                try {
                    Files.deleteIfExists(file);
                } catch (IOException ignored) {
                    // The test asserts the final state; a failed delete is visible there.
                }
            });
        } catch (IOException ignored) {
            // The test asserts the final state; a failed delete is visible there.
        }
    }

    private static final class FinalizerFixture implements AutoCloseable {
        private ReplayId replayId;
        private final Path workspace;
        private final LocalReplayStorage storage;
        private final CatalogFixture repository = new CatalogFixture();
        private final List<dev.voldechse.replayframework.api.marker.Marker> writtenMarkers =
                new CopyOnWriteArrayList<>();
        private final java.util.concurrent.atomic.AtomicInteger markerWriteFailures =
                new java.util.concurrent.atomic.AtomicInteger();
        private final java.util.concurrent.atomic.AtomicInteger stageFailures =
                new java.util.concurrent.atomic.AtomicInteger();
        private final java.util.concurrent.atomic.AtomicInteger stages =
                new java.util.concurrent.atomic.AtomicInteger();
        private final ReplayArtifactPublisher publisher;
        private final ReplayAdapter adapter;
        private final ReplayFinalizer finalizer;
        private final ReplayFinalizer.MarkerWriter markerWriter = (replayId, markers) -> {
            if (markerWriteFailures.getAndUpdate(count -> Math.max(0, count - 1)) > 0) {
                return CompletableFuture.failedFuture(new java.io.UncheckedIOException(new IOException("metadata is down")));
            }
            // Every write carries all markers so far; the store merges them.
            writtenMarkers.clear();
            writtenMarkers.addAll(markers);
            return CompletableFuture.completedFuture(null);
        };
        private final LeaseFixture leaseRepository = new LeaseFixture();
        private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
        private final RecordingLeaseManager leaseManager;
        private final ReplayDiagnostics diagnostics = new ReplayDiagnostics();
        private final List<Path> cleanedWorkspaces = new CopyOnWriteArrayList<>();
        private final RecordingCoordinator coordinator;

        private FinalizerFixture(Path temporaryDirectory) throws IOException {
            this(temporaryDirectory, Duration.ofHours(1));
        }

        private FinalizerFixture(Path temporaryDirectory, Duration retryWindow) throws IOException {
            workspace = Files.createDirectories(temporaryDirectory.resolve("workspace")).toRealPath();
            storage = new LocalReplayStorage(temporaryDirectory.resolve("storage"), Runnable::run);
            PacketRegistry registry = PacketRegistry.of(List.of(new PacketDescriptor(
                    "play.clientbound.test_state",
                    PacketPhase.PLAY,
                    PacketDescriptor.Direction.CLIENTBOUND,
                    1,
                    PacketDisposition.STATEFUL,
                    true,
                    true,
                    true,
                    "test/state")));
            adapter = adapter(registry);
            leaseManager = new RecordingLeaseManager(
                    leaseRepository,
                    Clock.fixed(Instant.parse("2026-08-25T10:00:00Z"), ZoneOffset.UTC),
                    Duration.ofSeconds(30),
                    Duration.ofSeconds(10),
                    scheduler,
                    Runnable::run,
                    UUID.fromString("44444444-4444-4444-4444-444444444444"));
            publisher = new ReplayArtifactPublisher(
                    failingStorage(),
                    new ReplayManifestCodec(),
                    new ArtifactIntegrityVerifier(),
                    Runnable::run,
                    temporaryDirectory.resolve("publisher-work"));
            finalizer = newFinalizer(retryWindow);
            finalizer.reportTo(diagnostics);
            AtomicReference<RecordingCoordinator> coordinatorRef = new AtomicReference<>();
            dev.voldechse.replayframework.core.capture.CaptureRouter router =
                    new dev.voldechse.replayframework.core.capture.CaptureRouter(
                            registry,
                            failure -> coordinatorRef.get().onAdapterFailure(failure),
                            (id, failure) -> coordinatorRef.get().onSinkFailure(id, failure));
            coordinator = new RecordingCoordinator(
                    adapter,
                    router,
                    repository,
                    recordingRequest -> CompletableFuture.completedFuture(
                            new ResolvedRecordingScope(
                                    recordingRequest.scope(),
                                    1L,
                                    Set.of(),
                                    List.of(),
                                    CapturePolicy.builder().build(),
                                    recordingRequest.participants())),
                    new RecordingCoordinator.RecordingTarget(
                            ReplayStorageBackend.LOCAL,
                            ReplayId::toString,
                            ignored -> workspace),
                    finalizer,
                    leaseManager,
                    Runnable::run,
                    event -> {
                    },
                    diagnostics,
                    TestWorldDimensions.ANY);
            coordinatorRef.set(coordinator);
        }

        /** The storage the publisher uses: {@code stage} fails while {@link #stageFailures} is positive. */
        private dev.voldechse.replayframework.storage.ReplayStorage failingStorage() {
            return (dev.voldechse.replayframework.storage.ReplayStorage) java.lang.reflect.Proxy.newProxyInstance(
                    dev.voldechse.replayframework.storage.ReplayStorage.class.getClassLoader(),
                    new Class<?>[] {dev.voldechse.replayframework.storage.ReplayStorage.class},
                    (proxy, method, arguments) -> {
                        if (method.getName().equals("stage")) {
                            stages.incrementAndGet();
                            if (stageFailures.getAndUpdate(count -> Math.max(0, count - 1)) > 0) {
                                return CompletableFuture.failedFuture(
                                        new IOException("storage is unreachable"));
                            }
                        }
                        try {
                            return method.invoke(storage, arguments);
                        } catch (java.lang.reflect.InvocationTargetException failure) {
                            throw failure.getCause();
                        }
                    });
        }

        private ReplayFinalizer newFinalizer(Duration retryWindow) {
            return new ReplayFinalizer(
                    repository,
                    publisher,
                    new dev.voldechse.replayframework.format.index.ReplayIndexWriter(),
                    adapter,
                    leaseManager,
                    markerWriter,
                    Runnable::run,
                    Clock.fixed(Instant.parse("2026-08-25T10:00:00Z"), ZoneOffset.UTC),
                    path -> {
                        cleanedWorkspaces.add(path);
                        deleteRecursively(path);
                    },
                    retryWindow,
                    Duration.ofMillis(1));
        }

        private RecordingSession start() {
            return start(dev.voldechse.replayframework.api.recording.ReplayBudget.builder()
                    .maxSegmentBytes(64L)
                    .maxQueueBytes(1024L)
                    .build());
        }

        private RecordingSession start(
                dev.voldechse.replayframework.api.recording.ReplayBudget budget) {
            RecordingSession session = coordinator.start(RecordingRequest.builder(DEFAULTS)
                    .title("finalizer test")
                    .description("finalizer test")
                    .scope(RecordingScope.builder().build())
                    .capturePolicy(CapturePolicy.builder().build())
                    .budget(budget)
                    .build()).toCompletableFuture().join();
            replayId = repository.row().replayId();
            return session;
        }

        @Override
        public void close() {
            leaseManager.close();
            scheduler.shutdownNow();
        }
    }

    private static ReplayAdapter adapter(PacketRegistry registry) {
        AdapterDescriptor descriptor = new AdapterDescriptor(
                "paper-26.2-test", 0, 1, registry.fingerprint());
        CaptureBridge bridge = new CaptureBridge() {
            @Override
            public void install(PacketSink sink, FailureHandler failureHandler) {
            }

            @Override
            public void uninstall() {
            }

            @Override
            public boolean installed() {
                return false;
            }
        };
        return new ReplayAdapter() {
            @Override
            public dev.voldechse.replayframework.adapter.SceneObservation sceneObservation() {
                return new dev.voldechse.replayframework.core.FakeSceneObservation();
            }

            @Override
            public AdapterDescriptor descriptor() {
                return descriptor;
            }

            @Override
            public PacketRegistry packetRegistry() {
                return registry;
            }

            @Override
            public CaptureBridge captureBridge() {
                return bridge;
            }

            @Override
            public CheckpointEncoder checkpointEncoder() {
                return request -> CompletableFuture.completedFuture(
                        new ReplayCheckpoint(0, request.elapsedNanos(), List.of()));
            }

            @Override
            public PlaybackBridge openPlayback(Player player) {
                return null;
            }
        };
    }

    private static final class CatalogFixture implements ReplayRepository {
        private final List<RecordingStatus> transitions = new CopyOnWriteArrayList<>();
        private ReplayRow row;
        private final java.util.concurrent.atomic.AtomicInteger availableFailures =
                new java.util.concurrent.atomic.AtomicInteger();
        private volatile Runnable onAvailableFailure = () -> {
        };

        @Override
        public synchronized CompletionStage<ReplayRow> create(ReplayCreate command) {
            row = new ReplayRow(
                    command.replayId(),
                    command.title(),
                    command.description(),
                    RecordingStatus.INITIALIZING,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    command.adapterId(),
                    command.protocolVersion(),
                    command.formatVersion(), command.payloadVersion(),
                    command.storageBackend(),
                    command.storageKey(),
                    0L,
                    0L,
                    0L,
                    0L,
                    0L,
                    Optional.empty(),
                    command.createdAt(),
                    Optional.empty(),
                    Optional.empty(),
                    Document.empty(),
                    0L,
                    0L);
            return CompletableFuture.completedFuture(row);
        }

        @Override
        public synchronized CompletionStage<Optional<ReplayRow>> find(ReplayId replayId) {
            return CompletableFuture.completedFuture(
                    row != null && row.replayId().equals(replayId) ? Optional.of(row) : Optional.empty());
        }

        @Override
        public CompletionStage<java.util.List<String>> metadataValues(
                net.kyori.adventure.key.Key key, int limit) {
            throw new UnsupportedOperationException();
        }

        @Override
        public CompletionStage<ReplayPage<ReplayRow>> page(ReplayQuery query) {
            return CompletableFuture.completedFuture(new ReplayPage<>(List.of(), Optional.empty()));
        }

        @Override
        public synchronized CompletionStage<ReplayRow> transition(ReplayTransition command) {
            if (row == null || !row.replayId().equals(command.replayId())
                    || row.status() != command.expectedStatus()) {
                return CompletableFuture.failedFuture(
                        new ReplayStateException(command.replayId(), command.expectedStatus()));
            }
            if (command.nextStatus() == RecordingStatus.AVAILABLE
                    && availableFailures.getAndUpdate(count -> Math.max(0, count - 1)) > 0) {
                onAvailableFailure.run();
                return CompletableFuture.failedFuture(new IllegalArgumentException("database is down"));
            }
            transitions.add(command.nextStatus());
            ReplayMetrics metrics = command.metrics().orElse(new ReplayMetrics(0L, 0L, 0L, 0L, 0L, "0".repeat(64)));
            row = new ReplayRow(
                    row.replayId(), row.title(), row.description(), command.nextStatus(),
                    command.completionReason(), command.failure().map(FailureDetails::code),
                    command.failure().map(FailureDetails::description), row.adapterId(),
                    row.protocolVersion(), row.formatVersion(), row.payloadVersion(), row.storageBackend(), row.storageKey(),
                    metrics.durationNanos(), metrics.totalBytes(), metrics.packetCount(),
                    metrics.segmentCount(), metrics.checkpointCount(), Optional.of(metrics.manifestSha256()), row.createdAt(),
                    command.startedAt().isPresent() ? command.startedAt() : row.startedAt(),
                    command.completedAt(), row.metadata(), row.metadataRevision(), row.entityVersion() + 1L);
            return CompletableFuture.completedFuture(row);
        }

        @Override
        public CompletionStage<Void> delete(ReplayId replayId) {
            return CompletableFuture.completedFuture(null);
        }

        private synchronized ReplayRow row() {
            return row;
        }
    }

    private static LeaseRepository.LeaseRow lease(ReplayId replayId) {
        Instant time = Instant.parse("2026-08-25T09:00:00Z");
        return new LeaseRepository.LeaseRow(
                replayId,
                UUID.fromString("66666666-6666-6666-6666-666666666666"),
                time,
                time,
                Instant.parse("2026-08-25T09:00:30Z"),
                0L);
    }

    private static ReplayRepository.ReplayRow row(ReplayId replayId, RecordingStatus status) {
        return new ReplayRepository.ReplayRow(
                replayId,
                "recovery",
                "recovery",
                status,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                "paper-26.2",
                0,
                1,
                1,
                ReplayStorageBackend.LOCAL,
                replayId.toString(),
                0L,
                0L,
                0L,
                0L,
                0L,
                Optional.of("0".repeat(64)),
                Instant.parse("2026-08-25T08:00:00Z"),
                Optional.empty(),
                Optional.empty(),
                Document.empty(),
                0L,
                0L);
    }

    private static final class RecoveryLeaseFixture implements LeaseRepository {
        private final List<LeaseRow> rows = new CopyOnWriteArrayList<>();
        private final List<ReplayId> released = new CopyOnWriteArrayList<>();

        @Override
        public CompletionStage<LeaseRow> acquire(LeaseAcquire command) {
            return CompletableFuture.failedFuture(new UnsupportedOperationException());
        }

        @Override
        public CompletionStage<Boolean> renew(LeaseRenew command) {
            return CompletableFuture.completedFuture(true);
        }

        @Override
        public CompletionStage<Boolean> release(ReplayId replayId, UUID runtimeInstanceId) {
            released.add(replayId);
            return CompletableFuture.completedFuture(true);
        }

        @Override
        public CompletionStage<List<LeaseRow>> findExpired(Instant now) {
            return CompletableFuture.completedFuture(List.copyOf(rows));
        }
    }

    private static final class RecoveryCatalogFixture implements ReplayRepository {
        private final Map<ReplayId, ReplayRow> rows = new HashMap<>();
        private final List<ReplayTransition> failureTransitions = new CopyOnWriteArrayList<>();

        @Override
        public CompletionStage<ReplayRow> create(ReplayCreate command) {
            return CompletableFuture.failedFuture(new UnsupportedOperationException());
        }

        @Override
        public synchronized CompletionStage<Optional<ReplayRow>> find(ReplayId replayId) {
            return CompletableFuture.completedFuture(Optional.ofNullable(rows.get(replayId)));
        }

        @Override
        public CompletionStage<java.util.List<String>> metadataValues(
                net.kyori.adventure.key.Key key, int limit) {
            throw new UnsupportedOperationException();
        }

        @Override
        public CompletionStage<ReplayPage<ReplayRow>> page(ReplayQuery query) {
            return CompletableFuture.completedFuture(new ReplayPage<>(List.of(), Optional.empty()));
        }

        @Override
        public synchronized CompletionStage<ReplayRow> transition(ReplayTransition command) {
            ReplayRow current = rows.get(command.replayId());
            if (current == null || current.status() != command.expectedStatus()) {
                return CompletableFuture.failedFuture(
                        new ReplayStateException(command.replayId(), command.expectedStatus()));
            }
            if (command.nextStatus() == RecordingStatus.FAILED) {
                failureTransitions.add(command);
            }
            ReplayMetrics metrics = command.metrics().orElse(new ReplayMetrics(0L, 0L, 0L, 0L, 0L, "0".repeat(64)));
            ReplayRow updated = new ReplayRow(
                    current.replayId(), current.title(), current.description(), command.nextStatus(),
                    command.completionReason(), command.failure().map(FailureDetails::code),
                    command.failure().map(FailureDetails::description), current.adapterId(),
                    current.protocolVersion(), current.formatVersion(), current.payloadVersion(), current.storageBackend(),
                    current.storageKey(), metrics.durationNanos(), metrics.totalBytes(),
                    metrics.packetCount(), metrics.segmentCount(), metrics.checkpointCount(),
                    Optional.of(metrics.manifestSha256()), current.createdAt(), current.startedAt(), command.completedAt(), current.metadata(),
                    current.metadataRevision(), current.entityVersion() + 1L);
            rows.put(command.replayId(), updated);
            return CompletableFuture.completedFuture(updated);
        }

        @Override
        public CompletionStage<Void> delete(ReplayId replayId) {
            return CompletableFuture.completedFuture(null);
        }
    }
}
