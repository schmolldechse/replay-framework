package dev.voldechse.replayframework.core.recording.recovery;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.core.port.LeaseRepository;
import dev.voldechse.replayframework.core.recording.publication.RecordingResumption;
import dev.voldechse.replayframework.core.recording.publication.RecordingWorkspaces;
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
import java.util.concurrent.CountDownLatch;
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

        RecordingMaintenance maintenance = maintenance(workspaces, statuses);
        try {
            maintenance.recoverNow();
        } finally {
            maintenance.close();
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
        RecordingMaintenance maintenance = new RecordingMaintenance(
                now -> emptyReport(),
                workspaces,
                (replay, directory) -> false,
                ignored -> {
                    throw new IllegalStateException("database");
                },
                CLOCK,
                Duration.ofMinutes(1),
                Duration.ofMinutes(1),
                Duration.ofDays(1),
                Duration.ofHours(1));
        try {
            maintenance.recoverNow();
        } finally {
            maintenance.close();
        }

        assertTrue(Files.exists(workspace));
    }

    @Test
    void recoveryFailureDoesNotRunCleanup(@TempDir Path temporaryDirectory) {
        RecordingWorkspaces workspaces = new RecordingWorkspaces(temporaryDirectory);
        Path workspace = workspaces.create(ReplayId.random());
        RecordingMaintenance maintenance = new RecordingMaintenance(
                now -> {
                    throw new IllegalStateException("database");
                },
                workspaces,
                (replay, directory) -> false,
                ignored -> Optional.empty(),
                CLOCK,
                Duration.ofMinutes(1),
                Duration.ofMinutes(1),
                Duration.ofDays(1),
                Duration.ofHours(1));
        try {
            assertThrows(IllegalStateException.class, maintenance::recoverNow);
        } finally {
            maintenance.close();
        }

        assertTrue(Files.exists(workspace));
    }

    @Test
    void periodicPassRunsRecovery(@TempDir Path temporaryDirectory) throws InterruptedException {
        RecordingWorkspaces workspaces = new RecordingWorkspaces(temporaryDirectory);
        AtomicInteger recoveries = new AtomicInteger();
        CountDownLatch recovered = new CountDownLatch(1);
        Function<Instant, RecordingRecoveryService.RecoveryReport> recovery = now -> {
            recoveries.incrementAndGet();
            recovered.countDown();
            return emptyReport();
        };
        RecordingMaintenance maintenance = new RecordingMaintenance(
                recovery,
                workspaces,
                (replay, directory) -> false,
                ignored -> Optional.empty(),
                CLOCK,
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
        }
    }

    @Test
    void periodicPassContinuesAPublicationWhoseLeaseWasStillHeld(@TempDir Path temporaryDirectory)
            throws InterruptedException {
        RecordingWorkspaces workspaces = new RecordingWorkspaces(temporaryDirectory);
        workspaces.create(ReplayId.random());
        AtomicInteger attempts = new AtomicInteger();
        CountDownLatch resumed = new CountDownLatch(1);
        RecordingResumption resumption = (replay, directory) -> {
            if (attempts.incrementAndGet() == 1) {
                throw new LeaseRepository.LeaseAlreadyHeldException(replay);
            }
            resumed.countDown();
            return true;
        };
        RecordingMaintenance maintenance = new RecordingMaintenance(
                now -> emptyReport(),
                workspaces,
                resumption,
                ignored -> Optional.of(RecordingStatus.FINALIZING),
                CLOCK,
                Duration.ofMillis(50),
                Duration.ofMinutes(1),
                Duration.ofDays(1),
                Duration.ofHours(1));
        try {
            maintenance.recoverNow();
            maintenance.startPeriodic();
            assertTrue(resumed.await(5, TimeUnit.SECONDS));
        } finally {
            maintenance.close();
        }
    }

    private static RecordingMaintenance maintenance(
            RecordingWorkspaces workspaces,
            Map<ReplayId, RecordingStatus> statuses) {
        return new RecordingMaintenance(
                now -> emptyReport(),
                workspaces,
                (replay, directory) -> false,
                id -> Optional.ofNullable(statuses.get(id)),
                CLOCK,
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
