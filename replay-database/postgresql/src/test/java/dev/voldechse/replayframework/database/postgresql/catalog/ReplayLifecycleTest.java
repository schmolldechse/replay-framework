package dev.voldechse.replayframework.database.postgresql.catalog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.failure.ReplayFailureCode;
import dev.voldechse.replayframework.api.failure.ReplayStorageException;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.api.recording.ReplayCompletionReason;
import dev.voldechse.replayframework.api.replay.ReplayNotFoundException;
import dev.voldechse.replayframework.api.replay.ReplayStateException;
import dev.voldechse.replayframework.core.port.ReplayRepository.FailureDetails;
import dev.voldechse.replayframework.core.port.ReplayRepository.ReplayRow;
import dev.voldechse.replayframework.database.postgresql.PersistenceTest;
import dev.voldechse.replayframework.storage.identity.StoreId;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** The life of a replay in the catalog, from its creation to its deletion. */
class ReplayLifecycleTest extends PersistenceTest {

    @Test
    void anAvailableReplayHasEverythingItsRecordingLeft() {
        ReplayId id = create("Finale", arena("castle"));
        assertEquals(RecordingStatus.INITIALIZING, find(id).status());
        assertEquals(Optional.empty(), find(id).startedAt());
        move(id, RecordingStatus.INITIALIZING, RecordingStatus.RECORDING);
        move(id, RecordingStatus.RECORDING, RecordingStatus.FINALIZING);
        StoreId store = StoreId.random();
        replays.place(id, store);
        ReplayRow available = move(id, RecordingStatus.FINALIZING, RecordingStatus.AVAILABLE);

        assertEquals(available, find(id));
        assertEquals(Optional.of(store), available.store());
        assertEquals(Optional.of(DIGEST), available.manifestSha256());
        assertEquals(Optional.of(ReplayCompletionReason.MANUAL), available.completionReason());
        assertEquals(CREATED, available.createdAt());
        assertEquals(Optional.of(CREATED.plusSeconds(1)), available.startedAt());
        assertEquals(Optional.of(CREATED.plusSeconds(61)), available.completedAt());
        assertEquals(List.of(60_000_000_000L, 2L, 3L, 4L, 5L), List.of(available.durationNanos(),
                available.totalBytes(), available.packetCount(), available.segmentCount(),
                available.checkpointCount()));
        assertEquals(arena("castle"), available.metadata());
    }

    @Test
    void aTransitionNeedsTheStateItExpects() {
        assertThrows(ReplayNotFoundException.class, () -> move(
                ReplayId.random(), RecordingStatus.INITIALIZING, RecordingStatus.RECORDING));
        ReplayId id = create("Raced", Document.empty());
        move(id, RecordingStatus.INITIALIZING, RecordingStatus.RECORDING);

        assertThrows(ReplayStateException.class,
                () -> move(id, RecordingStatus.INITIALIZING, RecordingStatus.RECORDING));
        assertEquals(RecordingStatus.RECORDING, find(id).status());
    }

    @Test
    void aReplayIsPlacedInOneStoreAfterItsRecordingAndBeforeItIsAvailable() {
        StoreId store = StoreId.random();
        assertThrows(ReplayNotFoundException.class, () -> replays.place(ReplayId.random(), store));
        ReplayId id = create("Placed", Document.empty());
        move(id, RecordingStatus.INITIALIZING, RecordingStatus.RECORDING);
        assertThrows(ReplayStateException.class, () -> replays.place(id, store));
        move(id, RecordingStatus.RECORDING, RecordingStatus.FINALIZING);

        assertThrows(ReplayStorageException.class,
                () -> move(id, RecordingStatus.FINALIZING, RecordingStatus.AVAILABLE),
                "the database refuses an available replay without a store");
        assertEquals(Optional.of(store), replays.place(id, store).store());
        assertEquals(Optional.of(store), replays.place(id, store).store(), "a repeated attempt");
        assertThrows(IllegalStateException.class, () -> replays.place(id, StoreId.random()));
        assertEquals(Optional.of(store), find(id).store());
    }

    @Test
    void aFailedReplayKeepsItsFailureUntilItIsDeleted() {
        ReplayId id = create("Failed", Document.empty());
        fail(id, RecordingStatus.INITIALIZING,
                new FailureDetails(ReplayFailureCode.STORAGE_ERROR, "disk full", CREATED.plusSeconds(5)));
        assertThrows(ReplayStateException.class, () -> replays.delete(id));

        ReplayRow deleting = move(id, RecordingStatus.FAILED, RecordingStatus.DELETING);
        assertEquals(Optional.of("disk full"), deleting.failureDescription());
        assertEquals(Optional.of(ReplayFailureCode.STORAGE_ERROR), deleting.failureCode());
        assertEquals(Optional.of(CREATED.plusSeconds(5)), deleting.completedAt());

        replays.delete(id);
        assertEquals(Optional.empty(), replays.find(id));
        assertThrows(ReplayNotFoundException.class, () -> replays.delete(id));
    }

    /** A change writes what it is about, and not the metadata with all markers of the recording. */
    @Test
    void aTransitionIsOneStatementThatWritesOnlyWhatChanges() {
        ReplayId id = create("Written", arena("castle"));

        List<String> statements = database.statements(
                () -> move(id, RecordingStatus.INITIALIZING, RecordingStatus.RECORDING));

        assertEquals(1, statements.size(), statements.toString());
        String written = statements.getFirst().split("(?i) where ")[0];
        assertEquals(List.of(true, true, false, false), List.of(written.contains("status"),
                written.contains("started_at"), written.contains("title"), written.contains("metadata")), written);
    }

    @Test
    void aFailureOfTheDatabaseReachesTheCallerAsAStorageFailure() {
        database.execute("drop table replay_framework.replay cascade");

        ReplayStorageException failure =
                assertThrows(ReplayStorageException.class, () -> replays.find(ReplayId.random()));
        assertEquals(ReplayFailureCode.DATABASE_ERROR, failure.code());
    }

    private ReplayRow find(ReplayId id) {
        return replays.find(id).orElseThrow();
    }
}
