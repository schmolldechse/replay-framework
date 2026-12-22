package dev.voldechse.replayframework.core.artifact;

import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.replay.IncompatibleReplayException;
import dev.voldechse.replayframework.core.artifact.ReplayStores.Whereabouts;
import dev.voldechse.replayframework.storage.ReplayStorage;
import dev.voldechse.replayframework.storage.identity.StoreId;
import dev.voldechse.replayframework.storage.local.LocalReplayStorage;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReplayStoresTest {
    private static final ReplayId REPLAY = ReplayId.random();

    /** The clock of the stores under test. */
    private volatile long now;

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
        assertEquals(Whereabouts.MISSING, whereabouts(stores, identity));
        assertFalse(Files.exists(root), "looking for a store does not create one");
    }

    @Test
    void noticesThatAnotherServerPutTheFirstReplayIntoASharedStore(@TempDir Path directory) throws IOException {
        Path shared = directory.resolve("shared");
        ReplayStores here = stores(Map.of("main", new LocalReplayStorage(shared)), "main");
        here.survey();

        StoreId identity = stores(Map.of("main", new LocalReplayStorage(shared)), "main").active();

        assertEquals(Whereabouts.HERE, whereabouts(here, identity));
    }

    @Test
    void anUnreachableStoreIsNotAMissingOne() {
        Counting away = new Counting();
        away.unreachable = true;
        ReplayStores stores = stores(Map.of("away", away, "main", new Counting()), "main");
        stores.survey();

        IOException failure = assertThrows(IOException.class, () -> stores.holding(REPLAY, away.id()));

        assertEquals("store away did not answer", failure.getSuppressed()[0].getMessage());
        assertEquals(Whereabouts.UNREACHABLE, whereabouts(stores, away.id()));
    }

    @Test
    void aListTakesAnAnswerForTenSecondsAndAsksAgainAfterwards() {
        Counting store = new Counting();
        ReplayStores stores = stores(Map.of("main", store), "main");
        stores.survey();

        assertEquals(Whereabouts.HERE, whereabouts(stores, store.id()));
        assertEquals(1, store.asked);

        now += Duration.ofSeconds(11).toNanos();
        assertEquals(Whereabouts.HERE, whereabouts(stores, store.id()));
        assertEquals(2, store.asked);
    }

    @Test
    void aStoreThatWentAwayAfterItAnsweredIsNoticed(@TempDir Path directory) throws IOException {
        Path root = directory.resolve("mounted");
        Counting away = new Counting();
        ReplayStores stores = stores(Map.of("disk", new LocalReplayStorage(root), "away", away), "disk");
        StoreId disk = stores.active();
        stores.survey();
        assertEquals(Map.of(disk, Whereabouts.HERE, away.id(), Whereabouts.HERE),
                stores.locate(Set.of(disk, away.id())));

        Files.move(root, directory.resolve("unmounted"));
        away.unreachable = true;
        now += Duration.ofSeconds(11).toNanos();

        assertEquals(Map.of(disk, Whereabouts.UNREACHABLE, away.id(), Whereabouts.UNREACHABLE),
                stores.locate(Set.of(disk, away.id())), "the disk may be the store that does not answer");
        away.unreachable = false;
        now += Duration.ofSeconds(11).toNanos();
        assertEquals(Map.of(disk, Whereabouts.MISSING, away.id(), Whereabouts.HERE),
                stores.locate(Set.of(disk, away.id())));
    }

    @Test
    void aStoreThatAnswersAgainIsHereAgain() {
        Counting store = new Counting();
        ReplayStores stores = stores(Map.of("main", store), "main");
        store.unreachable = true;
        stores.survey();
        assertEquals(Whereabouts.UNREACHABLE, whereabouts(stores, store.id()));
        assertEquals(1, store.asked, "a store that failed a moment ago is not asked for every list");

        store.unreachable = false;
        now += Duration.ofSeconds(11).toNanos();

        assertEquals(Whereabouts.HERE, whereabouts(stores, store.id()));
    }

    @Test
    void aSilentStoreDelaysAListBrieflyAndIsAskedOnceForAll() throws Exception {
        Silent silent = new Silent();
        ReplayStores stores = stores(Map.of("silent", silent, "main", new Counting()), "main");
        long begun = System.nanoTime();
        List<CompletableFuture<Whereabouts>> lists = new ArrayList<>();
        for (int list = 0; list < 10; list++) {
            CompletableFuture<Whereabouts> verdict = new CompletableFuture<>();
            lists.add(verdict);
            Thread.startVirtualThread(() -> verdict.complete(whereabouts(stores, silent.id())));
        }
        for (CompletableFuture<Whereabouts> list : lists) {
            assertEquals(Whereabouts.UNREACHABLE, list.get(5L, TimeUnit.SECONDS));
        }

        assertTrue(Duration.ofNanos(System.nanoTime() - begun).toMillis() < 3_000L);
        assertEquals(1, silent.asked.get());

        silent.answers.countDown();
        await(() -> whereabouts(stores, silent.id()) == Whereabouts.HERE);
        assertEquals(1, silent.asked.get(), "the late answer serves the next list");
    }

    @Test
    void aStoreThatFallsSilentCountsAsUnreachableBeforeItsRequestFails() {
        Silent silent = new Silent();
        silent.answers.countDown();
        ReplayStores stores = stores(Map.of("main", silent), "main");
        assertEquals(Whereabouts.HERE, whereabouts(stores, silent.id()));
        silent.answers = new CountDownLatch(1);

        now += Duration.ofSeconds(11).toNanos();
        assertEquals(Whereabouts.HERE, whereabouts(stores, silent.id()), "the question has just gone out");
        now += Duration.ofSeconds(11).toNanos();
        long begun = System.nanoTime();
        assertEquals(Whereabouts.UNREACHABLE, whereabouts(stores, silent.id()));
        assertTrue(Duration.ofNanos(System.nanoTime() - begun).toMillis() < 500L, "no list waits for it any more");
        assertEquals(2, silent.asked.get());

        silent.answers.countDown();
        await(() -> whereabouts(stores, silent.id()) == Whereabouts.HERE);
    }

    @Test
    void aSilentStoreDoesNotDelayAListWithoutItsReplays() {
        Silent silent = new Silent();
        Counting main = new Counting();
        ReplayStores stores = stores(Map.of("silent", silent, "main", main), "main");
        Thread.startVirtualThread(stores::survey);
        await(() -> main.asked == 1);
        long begun = System.nanoTime();

        assertEquals(Whereabouts.HERE, whereabouts(stores, main.id()));

        assertTrue(Duration.ofNanos(System.nanoTime() - begun).toMillis() < 500L);
        silent.answers.countDown();
    }

    @Test
    void closingDoesNotWaitForASilentStore() throws Exception {
        Silent silent = new Silent();
        ReplayStores stores = stores(Map.of("main", silent), "main");
        assertEquals(Whereabouts.UNREACHABLE, whereabouts(stores, silent.id()));

        stores.close();

        assertTrue(silent.interrupted.await(5L, TimeUnit.SECONDS));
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

    private ReplayStores stores(Map<String, ReplayStorage> stores, String active) {
        return new ReplayStores(stores, active, () -> now);
    }

    private static Whereabouts whereabouts(ReplayStores stores, StoreId identity) {
        return stores.locate(Set.of(identity)).get(identity);
    }

    /** Waits for something another thread does. */
    private static void await(BooleanSupplier condition) {
        long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while (!condition.getAsBoolean()) {
            assertTrue(System.nanoTime() < deadline, "it did not happen in time");
            Thread.onSpinWait();
        }
    }

    /** A store whose server takes the question and says nothing. */
    private static final class Silent extends FakeStorage {
        private final AtomicInteger asked = new AtomicInteger();
        private volatile CountDownLatch answers = new CountDownLatch(1);
        private final CountDownLatch interrupted = new CountDownLatch(1);

        @Override
        public Optional<StoreId> identity() throws IOException {
            asked.incrementAndGet();
            try {
                answers.await();
            } catch (InterruptedException ended) {
                interrupted.countDown();
                throw new InterruptedIOException();
            }
            return super.identity();
        }
    }

    private static final class Counting extends FakeStorage {
        private volatile boolean unreachable;
        private volatile int asked;
        private boolean closed;

        @Override
        public Optional<StoreId> identity() throws IOException {
            asked++;
            if (unreachable) {
                throw new IOException("connection refused");
            }
            return super.identity();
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
