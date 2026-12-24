package dev.voldechse.replayframework.database.postgresql.lease;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.failure.ReplayFailureCode;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.core.artifact.ArtifactIntegrityVerifier;
import dev.voldechse.replayframework.core.artifact.ReplayArtifactReader;
import dev.voldechse.replayframework.core.artifact.ReplayStores;
import dev.voldechse.replayframework.core.diagnostics.ReplayDiagnostics;
import dev.voldechse.replayframework.core.port.LeaseRepository.LeaseAcquire;
import dev.voldechse.replayframework.core.port.ReplayRepository.ReplayRow;
import dev.voldechse.replayframework.core.recording.recovery.RecordingRecoveryService;
import dev.voldechse.replayframework.database.postgresql.PersistenceTest;
import dev.voldechse.replayframework.format.manifest.ReplayManifestCodec;
import dev.voldechse.replayframework.storage.local.LocalReplayStorage;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The recovery of the core on the real catalog. */
class RecordingRecoveryTest extends PersistenceTest {

    @Test
    void aRecordingWhoseServerIsGoneFailsAndIsReleased(@TempDir Path directory) {
        ReplayId id = create("Abandoned", Document.empty());
        move(id, RecordingStatus.INITIALIZING, RecordingStatus.RECORDING);
        leases.acquire(new LeaseAcquire(
                id, UUID.randomUUID(), CREATED, CREATED, CREATED.plus(Duration.ofMinutes(1))));
        Instant now = CREATED.plus(Duration.ofHours(2));
        ReplayArtifactReader reader = new ReplayArtifactReader(
                new ReplayStores(Map.of("main", new LocalReplayStorage(directory.resolve("storage"))), "main"),
                replays,
                new ReplayManifestCodec(),
                new ArtifactIntegrityVerifier(),
                directory.resolve("reader-work"),
                new ReplayDiagnostics());

        RecordingRecoveryService.RecoveryReport report = new RecordingRecoveryService(leases, replays, reader,
                Clock.fixed(now, ZoneOffset.UTC), Duration.ofMinutes(30), _ -> false).recoverExpired(now);

        assertEquals(1, report.expiredLeases());
        assertEquals(List.of(id), report.failed());
        ReplayRow recovered = replays.find(id).orElseThrow();
        assertEquals(RecordingStatus.FAILED, recovered.status());
        assertEquals(Optional.of(ReplayFailureCode.SERVER_CRASH), recovered.failureCode());
        assertEquals(List.of(), leases.findExpired(now));
    }
}
