package dev.voldechse.replayframework.core.artifact;

import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.replay.IncompatibleReplayException;
import dev.voldechse.replayframework.storage.ReplayStorage;
import dev.voldechse.replayframework.storage.identity.StoreId;
import dev.voldechse.replayframework.storage.local.LocalReplayStorage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReplayStoresTest {
    private static final ReplayId REPLAY = ReplayId.random();

    @Test
    void findsAStoreByItsIdentityWhateverItIsCalled() throws IOException {
        Counting first = new Counting();
        Counting second = new Counting();
        ReplayStores stores = stores(Map.of("first", first, "second", second), "first");

        assertSame(second, stores.holding(REPLAY, second.id()));
        assertEquals(first.id(), stores.active());
    }

    @Test
    void asksOnlyTheStoreThatHadTheIdentityBefore() throws IOException {
        Counting local = new Counting();
        Counting remote = new Counting();
        Map<String, ReplayStorage> ordered = new LinkedHashMap<>();
        ordered.put("remote", remote);
        ordered.put("local", local);
        ReplayStores stores = stores(ordered, "local");
        stores.survey();
        remote.unreachable = true;

        assertSame(local, stores.holding(REPLAY, local.id()));

        assertEquals(1, remote.asked, "a remote store that is away does not slow the local one down");
    }

    @Test
    void doesNotMistakeAnEmptiedDirectoryForTheStoreThatWasThere(@TempDir Path directory) throws IOException {
        Path root = directory.resolve("mounted");
        ReplayStores stores = stores(Map.of("main", new LocalReplayStorage(root)), "main");
        StoreId identity = stores.active();
        assertTrue(Files.exists(root.resolve("store.json")));

        Files.move(root, directory.resolve("unmounted"));

        assertThrows(IncompatibleReplayException.class, () -> stores.holding(REPLAY, identity));
        assertEquals(Set.of(identity), stores.missing(Set.of(identity)));
        assertFalse(Files.exists(root), "looking for a store does not create one");
    }

    @Test
    void noticesThatAnotherServerPutTheFirstReplayIntoASharedStore(@TempDir Path directory) throws IOException {
        Path shared = directory.resolve("shared");
        ReplayStores here = stores(Map.of("main", new LocalReplayStorage(shared)), "main");
        here.survey();

        StoreId identity = stores(Map.of("main", new LocalReplayStorage(shared)), "main").active();

        assertEquals(Set.of(), here.missing(Set.of(identity)));
    }

    @Test
    void anUnreachableStoreIsNotAMissingOne() {
        Counting away = new Counting();
        away.unreachable = true;
        ReplayStores stores = stores(Map.of("away", away, "main", new Counting()), "main");
        stores.survey();

        IOException failure = assertThrows(IOException.class, () -> stores.holding(REPLAY, away.id()));

        assertEquals("store away did not answer", failure.getSuppressed()[0].getMessage());
        assertEquals(Set.of(), stores.missing(Set.of(away.id())));
    }

    @Test
    void judgesAListByAskingUnusedStoresOnceAndTheOthersNotAtAll() {
        Counting used = new Counting();
        Counting unused = new Counting();
        unused.used = false;
        ReplayStores stores = stores(Map.of("used", used, "unused", unused), "used");
        stores.survey();
        Set<StoreId> elsewhere = Set.of(StoreId.random(), StoreId.random(), StoreId.random());

        assertEquals(elsewhere, stores.missing(elsewhere));
        assertEquals(1, used.asked);
        assertEquals(2, unused.asked);

        assertEquals(Set.of(), stores.missing(Set.of(used.id())));
        assertEquals(2, unused.asked, "nothing is missing, so no store is asked");
    }

    @Test
    void anUnusedStoreThatGoesAwayIsNotAskedForEveryList() {
        Counting unused = new Counting();
        unused.used = false;
        ReplayStores stores = stores(Map.of("main", unused), "main");
        stores.survey();
        unused.unreachable = true;

        assertEquals(Set.of(), stores.missing(Set.of(StoreId.random())));
        assertEquals(Set.of(), stores.missing(Set.of(StoreId.random())));

        assertEquals(2, unused.asked);
    }

    @Test
    void refusesACopyOfAStoreBesideTheOriginal() {
        StoreId identity = StoreId.random();
        ReplayStores stores = stores(Map.of(
                "original", new FakeStorage(identity), "copy", new FakeStorage(identity)), "original");
        stores.survey();

        assertTrue(assertThrows(IOException.class, () -> stores.holding(REPLAY, identity))
                .getMessage().contains("one is a copy of the other"));
        assertThrows(IOException.class, stores::active);
    }

    @Test
    void needsTheActiveStoreAmongTheStores() {
        assertThrows(IllegalArgumentException.class, () -> stores(Map.of("main", new Counting()), "other"));
    }

    @Test
    void closesEveryStoreAlsoWhenOneFails() {
        Counting first = new Counting();
        Counting second = new Counting();
        first.unreachable = true;
        second.unreachable = true;
        ReplayStores stores = stores(Map.of("first", first, "second", second), "first");

        assertEquals(2, assertThrows(IOException.class, stores::close).getSuppressed().length);
        assertTrue(first.closed && second.closed);
    }

    private static ReplayStores stores(Map<String, ReplayStorage> stores, String active) {
        return new ReplayStores(stores, active);
    }

    private static final class Counting extends FakeStorage {
        private boolean unreachable;
        private boolean used = true;
        private int asked;
        private boolean closed;

        @Override
        public Optional<StoreId> identity() throws IOException {
            asked++;
            if (unreachable) {
                throw new IOException("connection refused");
            }
            return used ? super.identity() : Optional.empty();
        }

        @Override
        public void close() throws IOException {
            closed = true;
            if (unreachable) {
                throw new IOException("connection refused");
            }
        }
    }
}
