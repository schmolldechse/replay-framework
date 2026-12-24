package dev.voldechse.replayframework.core.diagnostics;

import dev.voldechse.replayframework.api.id.PlaybackSessionId;
import dev.voldechse.replayframework.api.id.RecordingSessionId;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.marker.MarkerKey;
import dev.voldechse.replayframework.api.playback.PlaybackSnapshot;
import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.api.playback.PlaybackStatus;
import dev.voldechse.replayframework.api.recording.RecordingSession;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.api.failure.ReplayFailureCode;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertFalse;

class ReplayDiagnosticsTest {

    @Test
    void snapshotDefensivelyCopiesAndSortsStateLists() {
        RecordingSessionId first = new RecordingSessionId(UUID.fromString(
                "00000000-0000-0000-0000-000000000002"));
        RecordingSessionId second = new RecordingSessionId(UUID.fromString(
                "00000000-0000-0000-0000-000000000001"));
        List<ReplayDiagnosticsSnapshot.RecordingState> recordings = new ArrayList<>(List.of(
                recording(second), recording(first)));
        List<ReplayDiagnosticsSnapshot.PlaybackState> playbacks = new ArrayList<>(List.of(
                playback(PlaybackSessionId.random())));

        ReplayDiagnosticsSnapshot snapshot = new ReplayDiagnosticsSnapshot(
                Instant.now(),
                recordings,
                playbacks,
                12L,
                3L,
                4L,
                5L,
                6L,
                Optional.of(Duration.ofMillis(7)));

        recordings.clear();
        playbacks.clear();

        assertEquals(List.of(second, first), snapshot.recordings().stream()
                .map(ReplayDiagnosticsSnapshot.RecordingState::sessionId)
                .toList());
        assertFalse(snapshot.playbacks().isEmpty());
        assertEquals(12L, snapshot.queuedBytes());
    }

    @Test
    void countsCacheUseAndMeasuresStorageOperations() throws IOException {
        ReplayDiagnostics diagnostics = new ReplayDiagnostics();
        diagnostics.packetCaptured(4L);
        diagnostics.cacheHit();
        diagnostics.cacheMiss();
        String stored = diagnostics.measureStorage(128L, () -> {
            assertEquals(128L, diagnostics.snapshot().pendingUploadBytes());
            return "stored";
        });
        assertThrows(IOException.class, () -> diagnostics.measureStorage(64L, () -> {
            throw new IOException("storage is away");
        }));

        ReplayDiagnosticsSnapshot snapshot = diagnostics.snapshot();
        assertEquals("stored", stored);

        assertEquals(0L, snapshot.packetsPerSecond());
        assertEquals(1L, snapshot.cacheHits());
        assertEquals(1L, snapshot.cacheMisses());
        assertEquals(0L, snapshot.pendingUploadBytes());
        assertFalse(snapshot.lastStorageLatency().isEmpty());
    }

    @Test
    void terminalUpdateAfterFinishDoesNotRecreateTheEntry() {
        ReplayDiagnostics diagnostics = new ReplayDiagnostics();
        TestRecordingSession session = new TestRecordingSession(RecordingStatus.RECORDING);
        diagnostics.recordingStarted(session);
        assertEquals(1, diagnostics.retainedRecordingCount());

        diagnostics.recordingFinished(session.id());
        session.status = RecordingStatus.FAILED;
        diagnostics.recordingUpdated(session, 12L);

        assertEquals(0, diagnostics.retainedRecordingCount());
    }

    @Test
    void terminalRecordingIsNotRegistered() {
        ReplayDiagnostics diagnostics = new ReplayDiagnostics();
        TestRecordingSession session = new TestRecordingSession(RecordingStatus.AVAILABLE);

        diagnostics.recordingStarted(session);

        assertEquals(0, diagnostics.retainedRecordingCount());
    }

    @Test
    void activeUpdateStillRefreshesTheEntry() {
        ReplayDiagnostics diagnostics = new ReplayDiagnostics();
        TestRecordingSession session = new TestRecordingSession(RecordingStatus.RECORDING);
        diagnostics.recordingStarted(session);

        diagnostics.recordingUpdated(session, 12L);

        assertEquals(1, diagnostics.retainedRecordingCount());
        assertEquals(12L, diagnostics.snapshot().queuedBytes());
    }

    private static ReplayDiagnosticsSnapshot.RecordingState recording(RecordingSessionId id) {
        return new ReplayDiagnosticsSnapshot.RecordingState(
                id,
                ReplayId.random(),
                RecordingStatus.RECORDING,
                Duration.ZERO,
                0L,
                0L,
                0L);
    }

    private static final class TestRecordingSession implements RecordingSession {
        private final RecordingSessionId id = RecordingSessionId.random();
        private final ReplayId replayId = ReplayId.random();
        private RecordingStatus status;

        private TestRecordingSession(RecordingStatus status) {
            this.status = status;
        }

        @Override
        public RecordingSessionId id() {
            return id;
        }

        @Override
        public ReplayId replayId() {
            return replayId;
        }

        @Override
        public RecordingStatus status() {
            return status;
        }

        @Override
        public Metrics metrics() {
            return new RecordingSession.Metrics(Duration.ZERO, 0L, 0L, 0L, 0L);
        }

        @Override
        public Optional<ReplayFailureCode> failureCode() {
            return Optional.empty();
        }

        @Override
        public Optional<String> failureDescription() {
            return Optional.empty();
        }

        @Override
        public CompletionStage<RecordingSession> stop() {
            return CompletableFuture.completedFuture(this);
        }

        @Override
        public CompletionStage<dev.voldechse.replayframework.api.event.ReplayEventPublisher.RecordingCompleted> completion() {
            return new CompletableFuture<>();
        }

        @Override
        public <T> dev.voldechse.replayframework.api.recording.MarkResult mark(MarkerKey<T> key, T value) {
            return dev.voldechse.replayframework.api.recording.MarkResult.NOT_RECORDING;
        }

        @Override
        public <T> dev.voldechse.replayframework.api.recording.MarkResult mark(MarkerKey<T> key, T value, String style) {
            return dev.voldechse.replayframework.api.recording.MarkResult.NOT_RECORDING;
        }
    }

    private static ReplayDiagnosticsSnapshot.PlaybackState playback(PlaybackSessionId id) {
        return new ReplayDiagnosticsSnapshot.PlaybackState(
                id,
                ReplayId.random(),
                UUID.randomUUID(),
                new PlaybackSnapshot(
                        Duration.ZERO,
                        Duration.ofSeconds(1),
                        PlaybackSpeed.NORMAL,
                        PlaybackStatus.PAUSED,
                        Duration.ZERO,
                        Duration.ZERO));
    }
}
