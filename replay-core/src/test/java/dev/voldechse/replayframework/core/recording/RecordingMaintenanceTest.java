package dev.voldechse.replayframework.core.recording;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.core.port.LeaseRepository;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RecordingMaintenanceTest {
    private static final Instant NOW = Instant.parse("2026-08-25T10:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    @Test
    void startupPassDeletesAvailableExpiredFailedAndOldOrphanWorkspaces(
            @TempDir Path temporaryDirectory) throws IOException {
        RecordingWorkspaces workspaces = new RecordingWorkspaces(temporaryDirectory);
        ReplayId availableId = ReplayId.random();
        ReplayId failedOldId = ReplayId.random();
        ReplayId failedFreshId = ReplayId.random();
        ReplayId activeId = ReplayId.random();
        ReplayId orphanOldId = ReplayId.random();
        ReplayId orphanFreshId = ReplayId.random();
        Path available = workspaces.create(availableId);
        Path failedOld = workspaces.create(failedOldId);
        Path failedFresh = workspaces.create(failedFreshId);
        Path active = workspaces.create(activeId);
        Path orphanOld = workspaces.create(orphanOldId);
        Path orphanFresh = workspaces.create(orphanFreshId);

        Map<ReplayId, RecordingStatus> statuses = new HashMap<>();
        statuses.put(availableId, RecordingStatus.AVAILABLE);
        statuses.put(failedOldId, RecordingStatus.FAILED);
        statuses.put(failedFreshId, RecordingStatus.FAILED);
        statuses.put(activeId, RecordingStatus.RECORDING);

        set(workspaces, failedOldId, NOW.minus(Duration.ofDays(2)));
        set(workspaces, failedFreshId, NOW.minus(Duration.ofHours(1)));
        set(workspaces, orphanOldId, NOW.minus(Duration.ofDays(2)));
        set(workspaces, orphanFreshId, NOW.minus(Duration.ofMinutes(10)));

        ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
        RecordingMaintenance maintenance = maintenance(workspaces, statuses, scheduler);
        try {
            maintenance.recoverNow().toCompletableFuture().join();
        } finally {
            maintenance.close();
            scheduler.shutdownNow();
        }

        assertFalse(Files.exists(available));
        assertFalse(Files.exists(failedOld));
        assertTrue(Files.exists(failedFresh));
        assertTrue(Files.exists(active));
        assertFalse(Files.exists(orphanOld));
        assertTrue(Files.exists(orphanFresh));
    }

    @Test
    void lookupFailureKeepsTheWorkspace(@TempDir Path temporaryDirectory) {
        RecordingWorkspaces workspaces = new RecordingWorkspaces(temporaryDirectory);
        ReplayId id = ReplayId.random();
        Path workspace = workspaces.create(id);
        ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
        RecordingMaintenance maintenance = new RecordingMaintenance(
                now -> CompletableFuture.completedFuture(emptyReport()),
                workspaces,
                (replay, directory) -> CompletableFuture.completedFuture(false),
                ignored -> CompletableFuture.failedFuture(new IllegalStateException("database")),
                CLOCK,
                scheduler,
                Runnable::run,
                Duration.ofMinutes(1),
                Duration.ofMinutes(1),
                Duration.ofDays(1),
                Duration.ofHours(1));
        try {
            maintenance.recoverNow().toCompletableFuture().join();
        } finally {
            maintenance.close();
            scheduler.shutdownNow();
        }

        assertTrue(Files.exists(workspace));
    }

    @Test
    void recoveryFailureDoesNotRunCleanup(@TempDir Path temporaryDirectory) {
        RecordingWorkspaces workspaces = new RecordingWorkspaces(temporaryDirectory);
        Path workspace = workspaces.create(ReplayId.random());
        ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
        RecordingMaintenance maintenance = new RecordingMaintenance(
                now -> CompletableFuture.failedFuture(new IllegalStateException("database")),
                workspaces,
                (replay, directory) -> CompletableFuture.completedFuture(false),
                ignored -> CompletableFuture.completedFuture(Optional.empty()),
                CLOCK,
                scheduler,
                Runnable::run,
                Duration.ofMinutes(1),
                Duration.ofMinutes(1),
                Duration.ofDays(1),
                Duration.ofHours(1));
        try {
            assertThrows(CompletionException.class,
                    () -> maintenance.recoverNow().toCompletableFuture().join());
        } finally {
            maintenance.close();
            scheduler.shutdownNow();
        }

        assertTrue(Files.exists(workspace));
    }

    @Test
    void periodicPassRunsRecovery(@TempDir Path temporaryDirectory) throws InterruptedException {
        RecordingWorkspaces workspaces = new RecordingWorkspaces(temporaryDirectory);
        ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
        AtomicInteger recoveries = new AtomicInteger();
        CountDownLatch recovered = new CountDownLatch(1);
        Function<Instant, CompletionStage<RecordingRecoveryService.RecoveryReport>> recovery = now -> {
            recoveries.incrementAndGet();
            recovered.countDown();
            return CompletableFuture.completedFuture(emptyReport());
        };
        RecordingMaintenance maintenance = new RecordingMaintenance(
                recovery,
                workspaces,
                (replay, directory) -> CompletableFuture.completedFuture(false),
                ignored -> CompletableFuture.completedFuture(Optional.empty()),
                CLOCK,
                scheduler,
                Runnable::run,
                Duration.ofMillis(50),
                Duration.ofMinutes(1),
                Duration.ofDays(1),
                Duration.ofHours(1));
        try {
            maintenance.startPeriodic();
            assertTrue(recovered.await(5, TimeUnit.SECONDS));
            assertTrue(recoveries.get() >= 1);
        } finally {
            maintenance.close();
            scheduler.shutdownNow();
        }
    }

    @Test
    void periodicPassContinuesAPublicationWhoseLeaseWasStillHeld(@TempDir Path temporaryDirectory)
            throws InterruptedException {
        RecordingWorkspaces workspaces = new RecordingWorkspaces(temporaryDirectory);
        workspaces.create(ReplayId.random());
        ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
        AtomicInteger attempts = new AtomicInteger();
        CountDownLatch resumed = new CountDownLatch(1);
        RecordingResumption resumption = (replay, directory) -> {
            if (attempts.incrementAndGet() == 1) {
                return CompletableFuture.failedFuture(
                        new LeaseRepository.LeaseAlreadyHeldException(replay));
            }
            resumed.countDown();
            return CompletableFuture.completedFuture(true);
        };
        RecordingMaintenance maintenance = new RecordingMaintenance(
                now -> CompletableFuture.completedFuture(emptyReport()),
                workspaces,
                resumption,
                ignored -> CompletableFuture.completedFuture(Optional.of(RecordingStatus.FINALIZING)),
                CLOCK,
                scheduler,
                Runnable::run,
                Duration.ofMillis(50),
                Duration.ofMinutes(1),
                Duration.ofDays(1),
                Duration.ofHours(1));
        try {
            maintenance.recoverNow().toCompletableFuture().join();
            maintenance.startPeriodic();
            assertTrue(resumed.await(5, TimeUnit.SECONDS));
        } finally {
            maintenance.close();
            scheduler.shutdownNow();
        }
    }

    private static RecordingMaintenance maintenance(
            RecordingWorkspaces workspaces,
            Map<ReplayId, RecordingStatus> statuses,
            ScheduledExecutorService scheduler) {
        return new RecordingMaintenance(
                now -> CompletableFuture.completedFuture(emptyReport()),
                workspaces,
                (replay, directory) -> CompletableFuture.completedFuture(false),
                id -> CompletableFuture.completedFuture(Optional.ofNullable(statuses.get(id))),
                CLOCK,
                scheduler,
                Runnable::run,
                Duration.ofMinutes(1),
                Duration.ofMinutes(1),
                Duration.ofDays(1),
                Duration.ofHours(1));
    }

    private static RecordingRecoveryService.RecoveryReport emptyReport() {
        return new RecordingRecoveryService.RecoveryReport(0, 0, 0, 0, List.of());
    }

    private static void set(RecordingWorkspaces workspaces, ReplayId id, Instant modified)
            throws IOException {
        Files.setLastModifiedTime(workspaces.path(id), FileTime.from(modified));
    }
}
