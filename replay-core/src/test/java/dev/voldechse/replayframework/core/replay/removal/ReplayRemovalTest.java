package dev.voldechse.replayframework.core.replay.removal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.event.ReplayEventPublisher;
import dev.voldechse.replayframework.api.failure.ReplayFailureCode;
import dev.voldechse.replayframework.api.failure.ReplayStorageException;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.api.replay.ReplayNotFoundException;
import dev.voldechse.replayframework.api.replay.ReplayStateException;
import dev.voldechse.replayframework.core.artifact.FakeStorage;
import dev.voldechse.replayframework.core.port.ReplayRepository;
import dev.voldechse.replayframework.core.recording.publication.RecordingWorkspaces;
import dev.voldechse.replayframework.core.recording.session.TestCatalog;
import dev.voldechse.replayframework.storage.ReplayStorage;
import dev.voldechse.replayframework.storage.identity.StoreId;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/** The one way a replay is deleted, and what brings an interrupted deletion to its end. */
@Timeout(30)
class ReplayRemovalTest {
    private static final Instant NOW = Instant.parse("2026-12-22T20:00:00Z");

    private final ReplayId replay = ReplayId.random();
    private final List<String> order = new CopyOnWriteArrayList<>();
    private final List<ReplayEventPublisher.ReplayEvent> events = new CopyOnWriteArrayList<>();
    private final StoreFiles storage = new StoreFiles();

    @Test
    void endsWhoReadsTheReplayBeforeItsFilesGoAndReportsItOnce() throws IOException {
        TestCatalog catalog = catalog(RecordingStatus.AVAILABLE);

        removal(catalog).remove(replay);

        assertEquals(null, catalog.row());
        assertEquals(List.of("drop", "files", "drop"), order);
        assertEquals(List.of(new ReplayEventPublisher.ReplayDeleted(replay, NOW)), events);
    }

    @Test
    void anInterruptedDeletionIsFinishedWithoutBeingAskedForAgain() throws IOException {
        TestCatalog catalog = catalog(RecordingStatus.AVAILABLE);
        ReplayRemoval removal = removal(catalog);
        storage.failing = true;
        assertThrows(ReplayStorageException.class, () -> removal.remove(replay));
        assertEquals(RecordingStatus.DELETING, catalog.row().status());
        assertEquals(List.of(), events);

        removal.upkeep();
        assertEquals(RecordingStatus.DELETING, catalog.row().status());

        storage.failing = false;
        removal.upkeep();
        assertEquals(null, catalog.row());
        assertEquals(1, events.size());
    }

    @Test
    void neverStartsADeletionByItself() {
        for (RecordingStatus status : RecordingStatus.values()) {
            if (status == RecordingStatus.DELETING) {
                continue;
            }
            TestCatalog catalog = catalog(status);
            ReplayRepository.ReplayRow before = catalog.row();

            removal(catalog).upkeep();

            assertEquals(before, catalog.row());
        }
        assertEquals(List.of(), order);
        assertEquals(List.of(), events);
    }

    @Test
    void aStoreThatIsAwayLeavesEverythingAsItIs() {
        TestCatalog catalog = catalog(RecordingStatus.AVAILABLE);
        ReplayRepository.ReplayRow before = catalog.row();
        storage.unreachable = true;

        assertThrows(ReplayStorageException.class, () -> removal(catalog).remove(replay));

        assertEquals(before, catalog.row());
        assertEquals(List.of(), order);
        assertEquals(List.of(), events);
    }

    @Test
    void refusesWhatIsRecordedAndWhatDoesNotExist() {
        assertThrows(ReplayStateException.class, () -> removal(catalog(RecordingStatus.RECORDING)).remove(replay));
        assertThrows(ReplayNotFoundException.class, () -> removal(new TestCatalog()).remove(replay));
        assertEquals(List.of(), order);
    }

    @Test
    void whoAsksMeanwhileWaitsForTheDeletionThatRuns() throws Exception {
        TestCatalog catalog = catalog(RecordingStatus.AVAILABLE);
        ReplayRemoval removal = removal(catalog);
        storage.proceed = new CountDownLatch(1);
        FutureTask<Void> first = started(removal);
        assertTrue(storage.begun.await(10L, TimeUnit.SECONDS));
        FutureTask<Void> second = started(removal);
        removal.upkeep();
        assertFalse(first.isDone());

        storage.proceed.countDown();

        first.get(10L, TimeUnit.SECONDS);
        second.get(10L, TimeUnit.SECONDS);
        assertEquals(List.of("drop", "files", "drop"), order);
        assertEquals(1, events.size());
    }

    @Test
    void onlyTheServerThatFinishesTheDeletionReportsIt() throws IOException {
        TestCatalog catalog = new TestCatalog(row(RecordingStatus.DELETING)) {
            @Override
            public synchronized void delete(ReplayId id) {
                super.delete(id);
                // The other server was faster by a moment.
                super.delete(id);
            }
        };

        removal(catalog).remove(replay);

        assertEquals(List.of(), events);
        assertEquals(List.of("drop", "files", "drop"), order);
    }

    @Test
    void aFailedRecordingTakesItsWorkspaceWithIt(@TempDir Path directory) throws IOException {
        RecordingWorkspaces workspaces = new RecordingWorkspaces(directory);
        Path sealed = workspaces.create(replay);
        Files.writeString(sealed.resolve("sealed.json"), "{}");

        removal(catalog(RecordingStatus.FAILED), workspaces).remove(replay);

        assertFalse(Files.exists(sealed));
    }

    @Test
    void aCompleteRecordingTheCatalogDoesNotKnowIsKept(@TempDir Path directory) throws IOException {
        RecordingWorkspaces workspaces = new RecordingWorkspaces(directory);
        Path sealed = workspaces.create(replay);
        Files.writeString(sealed.resolve("sealed.json"), "{}");
        Path unsealed = workspaces.create(ReplayId.random());

        // Without a grace: at once.
        removal(new TestCatalog(), workspaces).upkeep();

        assertTrue(Files.exists(sealed.resolve("sealed.json")));
        assertFalse(Files.exists(unsealed));
    }

    private FutureTask<Void> started(ReplayRemoval removal) {
        FutureTask<Void> task = new FutureTask<>(() -> {
            removal.remove(replay);
            return null;
        });
        Thread.startVirtualThread(task);
        return task;
    }

    private ReplayRemoval removal(TestCatalog catalog) {
        return removal(catalog, new LocalReplayData() {
            @Override
            public Collection<ReplayId> replays() {
                return List.of();
            }

            @Override
            public void drop(ReplayId dropped) {
                order.add("drop");
            }
        });
    }

    private ReplayRemoval removal(TestCatalog catalog, LocalReplayData kept) {
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        return new ReplayRemoval(
                catalog, FakeStorage.only(storage),
                new LocalReplays(List.of(kept),
                        id -> catalog.find(id).map(ReplayRepository.ReplayRow::status), clock, Duration.ZERO),
                events::add, clock);
    }

    private TestCatalog catalog(RecordingStatus status) {
        return new TestCatalog(row(status));
    }

    private ReplayRepository.ReplayRow row(RecordingStatus status) {
        boolean failed = status == RecordingStatus.FAILED;
        return new ReplayRepository.ReplayRow(
                replay, "Title", "", status, Optional.empty(),
                failed ? Optional.of(ReplayFailureCode.STORAGE_ERROR) : Optional.empty(),
                failed ? Optional.of("disk full") : Optional.empty(),
                "paper-26_2", 1, 1, 1, Optional.of(storage.id()), 0, 0, 0, 0, 0, Optional.empty(),
                NOW, Optional.empty(), Optional.empty(), Document.empty(), 0, 0);
    }

    /** A store that can be away, fail, or take its time. */
    private final class StoreFiles extends FakeStorage implements ReplayStorage {
        private final CountDownLatch begun = new CountDownLatch(1);
        private volatile CountDownLatch proceed = new CountDownLatch(0);
        private volatile boolean unreachable;
        private volatile boolean failing;

        @Override
        public Optional<StoreId> identity() throws IOException {
            if (unreachable) {
                throw new IOException("connection refused");
            }
            return super.identity();
        }

        @Override
        public void delete(ReplayId id) throws IOException {
            begun.countDown();
            try {
                proceed.await();
            } catch (InterruptedException interrupted) {
                throw new IOException(interrupted);
            }
            if (failing) {
                throw new IOException("connection reset");
            }
            order.add("files");
        }
    }
}
