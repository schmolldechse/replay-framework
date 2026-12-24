package dev.voldechse.replayframework.core.port;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.metadata.MetadataRevisionOperation;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.api.failure.ReplayFailureCode;
import dev.voldechse.replayframework.api.metadata.MetadataConflictException;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;

class RepositoryPortValidationTest {

    @Test
    void replayCreateRejectsBlankTitle() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new ReplayRepository.ReplayCreate(
                        ReplayId.random(),
                        " ",
                        "description",
                        "paper-26_2",
                        1,
                        1,
                        1,
                        Instant.now(),
                        Document.empty()));
    }

    @Test
    void transitionRejectsSkippedLifecycleState() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new ReplayRepository.ReplayTransition(
                        ReplayId.random(),
                        RecordingStatus.INITIALIZING,
                        RecordingStatus.AVAILABLE,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty()));
    }

    @Test
    void aMetadataWriteMakesExactlyTheNextRevisionOfItsReplay() {
        ReplayId replayId = ReplayId.random();
        MetadataRepository.MetadataSnapshot current = snapshot(replayId, 0);

        assertSame(current, write(replayId, 0, state -> state).applyTo(current));
        assertEquals(1L, write(replayId, 0, state -> snapshot(replayId, 1)).applyTo(current).revision());
        assertThrows(MetadataConflictException.class,
                () -> write(replayId, 1, state -> snapshot(replayId, 2)).applyTo(current));
        assertThrows(IllegalStateException.class,
                () -> write(replayId, 0, state -> snapshot(replayId, 2)).applyTo(current));
        assertThrows(IllegalStateException.class,
                () -> write(replayId, 0, state -> snapshot(ReplayId.random(), 1)).applyTo(current));
    }

    @Test
    void onlyRevisionZeroIsRecorded() {
        ReplayId replayId = ReplayId.random();

        assertThrows(IllegalArgumentException.class, () -> new MetadataRepository.MetadataRevisionRow(
                1, Instant.now(), MetadataRevisionOperation.RECORDED, snapshot(replayId, 1)));
        assertThrows(IllegalArgumentException.class, () -> new MetadataRepository.MetadataRevisionRow(
                0, Instant.now(), MetadataRevisionOperation.SET, snapshot(replayId, 0)));
        assertThrows(IllegalArgumentException.class, () -> new MetadataRepository.MetadataWrite(
                replayId, 0, MetadataRevisionOperation.RECORDED, Instant.now(), state -> state));
    }

    private static MetadataRepository.MetadataWrite write(
            ReplayId replayId, long expected, UnaryOperator<MetadataRepository.MetadataSnapshot> change) {
        return new MetadataRepository.MetadataWrite(
                replayId, expected, MetadataRevisionOperation.SET, Instant.now(), change);
    }

    private static MetadataRepository.MetadataSnapshot snapshot(ReplayId replayId, long revision) {
        return new MetadataRepository.MetadataSnapshot(
                replayId, "title", "description", revision, Document.builder().put("n", revision).build());
    }

    @Test
    void leaseRejectsExpiryBeforeHeartbeat() {
        Instant acquired = Instant.parse("2026-08-24T10:00:00Z");
        Instant heartbeat = acquired.plusSeconds(10);

        assertThrows(
                IllegalArgumentException.class,
                () -> new LeaseRepository.LeaseAcquire(
                        ReplayId.random(),
                        UUID.randomUUID(),
                        acquired,
                        heartbeat,
                        heartbeat));
    }

    @Test
    void failedTransitionRequiresFailureDetails() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new ReplayRepository.ReplayTransition(
                        ReplayId.random(),
                        RecordingStatus.RECORDING,
                        RecordingStatus.FAILED,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty()));
    }

    @Test
    void failureDetailsRequireNonBlankSafeDescription() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new ReplayRepository.FailureDetails(
                        ReplayFailureCode.INTERNAL_ERROR,
                        " ",
                        Instant.now()));
    }
}
