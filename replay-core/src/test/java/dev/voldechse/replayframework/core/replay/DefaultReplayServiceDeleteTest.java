package dev.voldechse.replayframework.core.replay;

import dev.voldechse.replayframework.adapter.AdapterDescriptor;
import dev.voldechse.replayframework.adapter.replay.StubReplayPackets;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.failure.ReplayException;
import dev.voldechse.replayframework.api.failure.ReplayFailureCode;
import dev.voldechse.replayframework.api.failure.ReplayStorageException;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.query.ReplayQuery;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.api.replay.IncompatibleReplayException;
import dev.voldechse.replayframework.api.replay.ReplayCompatibility;
import dev.voldechse.replayframework.api.replay.ReplayNotFoundException;
import dev.voldechse.replayframework.api.replay.ReplayStateException;
import dev.voldechse.replayframework.core.artifact.FakeStorage;
import dev.voldechse.replayframework.core.artifact.ReplayStores;
import dev.voldechse.replayframework.core.marker.MarkerRegistry;
import dev.voldechse.replayframework.core.metadata.MetadataDecoder;
import dev.voldechse.replayframework.core.metadata.MetadataRegistry;
import dev.voldechse.replayframework.core.port.ReplayRepository.ReplayRow;
import dev.voldechse.replayframework.core.reading.TestContent;
import dev.voldechse.replayframework.core.recording.session.TestCatalog;
import dev.voldechse.replayframework.core.replay.removal.TestRemoval;
import dev.voldechse.replayframework.storage.ArtifactKey;
import dev.voldechse.replayframework.storage.ReplayStorage;
import dev.voldechse.replayframework.storage.StagingReplay;
import dev.voldechse.replayframework.storage.identity.StoreId;
import dev.voldechse.replayframework.storage.local.LocalReplayStorage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletionException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DefaultReplayServiceDeleteTest {
    private static final AdapterDescriptor ADAPTER = new AdapterDescriptor("paper-26_2", 782, 1, StubReplayPackets.NO_NUMBERS);

    private final ReplayId id = ReplayId.random();

    @TempDir
    Path directory;

    @Test
    void deletesAReplayFromTheStoreThatHoldsItAfterNewRecordingsGoElsewhere() throws IOException {
        LocalReplayStorage old = published("old");
        LocalReplayStorage active = new LocalReplayStorage(directory.resolve("active"));
        TestCatalog catalog = catalog(RecordingStatus.AVAILABLE, old.identity());

        service(catalog, new ReplayStores(Map.of("old", old, "active", active), "active"))
                .delete(id).toCompletableFuture().join();

        assertEquals(null, catalog.row());
        assertEquals(List.of(RecordingStatus.DELETING), catalog.transitions);
        assertEquals(List.of("store.json"), files("old"));
    }

    @Test
    void refusesAReplayInAStoreThisServerDoesNotHaveAndChangesNothing() throws IOException {
        LocalReplayStorage elsewhere = published("elsewhere");
        TestCatalog catalog = catalog(RecordingStatus.AVAILABLE, elsewhere.identity());
        ReplayRow before = catalog.row();
        ReplayStores stores = FakeStorage.only(new LocalReplayStorage(directory.resolve("active")));

        IncompatibleReplayException failure =
                assertInstanceOf(IncompatibleReplayException.class, failureOf(catalog, stores));

        assertEquals(new ReplayCompatibility.StoreMissing(elsewhere.identity().orElseThrow().toString()),
                failure.compatibility());
        assertEquals(ReplayFailureCode.STORAGE_ERROR, failure.code());
        assertEquals(before, catalog.row());
        assertEquals(List.of("manifest.json", "store.json"), files("elsewhere"));
    }

    @Test
    void theEntriesOfALostStoreCanBeDeletedThroughAnEmptyOneWithItsIdentity() throws IOException {
        LocalReplayStorage lost = published("lost");
        TestCatalog catalog = catalog(RecordingStatus.AVAILABLE, lost.identity());
        Path stand = Files.createDirectories(directory.resolve("stand-in"));
        Files.copy(directory.resolve("lost/store.json"), stand.resolve("store.json"));

        service(catalog, FakeStorage.only(new LocalReplayStorage(stand)))
                .delete(id).toCompletableFuture().join();

        assertEquals(null, catalog.row());
    }

    @Test
    void theListSaysThatTheStoreIsMissing() throws IOException {
        LocalReplayStorage elsewhere = published("elsewhere");
        TestCatalog catalog = catalog(RecordingStatus.AVAILABLE, elsewhere.identity());
        ReplayStores stores = FakeStorage.only(new LocalReplayStorage(directory.resolve("active")));

        assertInstanceOf(ReplayCompatibility.StoreMissing.class, compatibility(catalog, stores));
    }

    @Test
    void theListKnowsTheFirstReplayAnotherServerPutIntoASharedStore() throws IOException {
        ReplayStores here = FakeStorage.only(new LocalReplayStorage(directory.resolve("shared")));
        here.survey();

        TestCatalog catalog = catalog(RecordingStatus.AVAILABLE, published("shared").identity());

        assertTrue(compatibility(catalog, here).playable());
    }

    @Test
    void theListDoesNotCallAReplayPlayableWhoseStoreDoesNotAnswer() {
        Unreliable storage = new Unreliable();
        storage.unreachable = true;

        ReplayCompatibility verdict = compatibility(
                catalog(RecordingStatus.AVAILABLE, Optional.of(storage.id())), FakeStorage.only(storage));

        assertFalse(verdict.playable());
        assertEquals(new ReplayCompatibility.StoreUnreachable(storage.id().toString()), verdict);
    }

    @Test
    void anUnreachableStoreLeavesTheReplayAsItIs() throws IOException {
        Unreliable storage = new Unreliable();
        TestCatalog catalog = catalog(RecordingStatus.AVAILABLE, Optional.of(storage.id()));
        ReplayRow before = catalog.row();
        storage.unreachable = true;

        assertInstanceOf(ReplayStorageException.class, failureOf(catalog, FakeStorage.only(storage)));

        assertEquals(before, catalog.row());
    }

    @Test
    void aDeletionThatFailedIsTakenUpAgain() {
        Unreliable storage = new Unreliable();
        TestCatalog catalog = catalog(RecordingStatus.AVAILABLE, Optional.of(storage.id()));
        storage.deleteFails = true;

        assertInstanceOf(ReplayStorageException.class, failureOf(catalog, FakeStorage.only(storage)));
        assertEquals(RecordingStatus.DELETING, catalog.row().status());

        storage.deleteFails = false;
        service(catalog, FakeStorage.only(storage)).delete(id).toCompletableFuture().join();
        assertEquals(null, catalog.row());
        assertEquals(1, storage.deleted);
    }

    @Test
    void deletesAFailedReplayThatWasNeverPlacedInAStoreWithoutAskingOne() {
        Unreliable storage = new Unreliable();
        storage.unreachable = true;
        TestCatalog catalog = catalog(RecordingStatus.FAILED, Optional.empty());

        service(catalog, FakeStorage.only(storage)).delete(id).toCompletableFuture().join();

        assertEquals(null, catalog.row());
        assertEquals(0, storage.deleted);
    }

    @Test
    void refusesAReplayThatIsStillBeingRecorded() {
        TestCatalog catalog = catalog(RecordingStatus.RECORDING, Optional.empty());

        assertInstanceOf(ReplayStateException.class, failureOf(catalog, FakeStorage.only(new Unreliable())));

        assertEquals(List.of(), catalog.transitions);
    }

    @Test
    void reportsAReplayThatDoesNotExist() {
        assertInstanceOf(ReplayNotFoundException.class,
                failureOf(new TestCatalog(), FakeStorage.only(new Unreliable())));
    }

    private ReplayException failureOf(TestCatalog catalog, ReplayStores stores) {
        return (ReplayException) assertThrows(CompletionException.class,
                () -> service(catalog, stores).delete(id).toCompletableFuture().join()).getCause();
    }

    private static ReplayCompatibility compatibility(TestCatalog catalog, ReplayStores stores) {
        return service(catalog, stores).querySummaries(ReplayQuery.builder().build())
                .toCompletableFuture().join().items().getFirst().compatibility();
    }

    private static DefaultReplayService service(TestCatalog catalog, ReplayStores stores) {
        return new DefaultReplayService(catalog, stores, TestRemoval.of(catalog, stores), TestContent.opensNothing(), () -> ADAPTER,
                new MetadataDecoder(new MetadataRegistry(new MarkerRegistry())), Runnable::run);
    }

    private TestCatalog catalog(RecordingStatus status, Optional<StoreId> store) {
        boolean failed = status == RecordingStatus.FAILED;
        return new TestCatalog(new ReplayRow(
                id, "Title", "", status, Optional.empty(),
                failed ? Optional.of(ReplayFailureCode.STORAGE_ERROR) : Optional.empty(),
                failed ? Optional.of("disk full") : Optional.empty(),
                ADAPTER.adapterId(), ADAPTER.protocolVersion(), 1, 1, store, 0, 0, 0, 0, 0, Optional.empty(),
                Instant.parse("2026-12-09T10:00:00Z"), Optional.empty(), Optional.empty(), Document.empty(), 0));
    }

    private LocalReplayStorage published(String name) throws IOException {
        LocalReplayStorage storage = new LocalReplayStorage(directory.resolve(name));
        storage.establishIdentity();
        StagingReplay staging = storage.stage(id);
        storage.put(staging, ArtifactKey.of("manifest.json"),
                Files.writeString(directory.resolve(name + "-manifest"), "{}"));
        storage.publish(staging);
        return storage;
    }

    private List<String> files(String store) throws IOException {
        try (var paths = Files.walk(directory.resolve(store))) {
            return paths.filter(Files::isRegularFile).map(path -> path.getFileName().toString()).sorted().toList();
        }
    }

    /** A storage that can be away, or fail while it deletes. */
    private static final class Unreliable extends FakeStorage implements ReplayStorage {
        private boolean unreachable;
        private boolean deleteFails;
        private int deleted;

        @Override
        public Optional<StoreId> identity() throws IOException {
            if (unreachable) {
                throw new IOException("connection refused");
            }
            return super.identity();
        }

        @Override
        public void delete(ReplayId replayId) throws IOException {
            if (deleteFails) {
                throw new IOException("connection reset");
            }
            deleted++;
        }
    }
}
