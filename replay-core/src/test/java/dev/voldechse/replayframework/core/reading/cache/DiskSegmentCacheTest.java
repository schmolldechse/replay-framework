package dev.voldechse.replayframework.core.reading.cache;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.replay.StubReplayPackets;
import dev.voldechse.replayframework.api.failure.ReplayStorageException;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.core.artifact.ArtifactIntegrityVerifier;
import dev.voldechse.replayframework.core.artifact.FakeStorage;
import dev.voldechse.replayframework.core.artifact.ReplayArtifactReader;
import dev.voldechse.replayframework.core.port.ReplayCatalogStub;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.manifest.ReplayManifest.ArtifactFile;
import dev.voldechse.replayframework.format.manifest.ReplayManifest.ArtifactType;
import dev.voldechse.replayframework.format.manifest.ReplayManifestCodec;
import dev.voldechse.replayframework.format.track.TrackId;
import dev.voldechse.replayframework.format.track.type.GlobalTrack;
import dev.voldechse.replayframework.storage.ArtifactKey;
import dev.voldechse.replayframework.storage.ByteRange;
import dev.voldechse.replayframework.storage.ReplayStorage;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The cache takes its contents from the disk when it is created and never from a later lookup. */
class DiskSegmentCacheTest {
    private static final ReplayId REPLAY_ID = ReplayId.parse("33333333-3333-3333-3333-333333333333");
    private static final long NOW = System.currentTimeMillis() - 3_600_000L;

    @Test
    void restartEnforcesTheBudgetAndKeepsTheNewestSegments(@TempDir Path directory) throws IOException {
        Path segments = segmentsOf(directory);
        byte[] oldest = bytes('a', 10);
        byte[] middle = bytes('b', 10);
        byte[] newest = bytes('c', 10);
        store(segments, oldest, NOW - 3_000L);
        store(segments, newest, NOW - 1_000L);
        store(segments, middle, NOW - 2_000L);

        cache(directory, 20L).close();

        assertFalse(Files.exists(segments.resolve(sha256(oldest) + ".segment")));
        assertTrue(Files.exists(segments.resolve(sha256(middle) + ".segment")));
        assertTrue(Files.exists(segments.resolve(sha256(newest) + ".segment")));
    }

    @Test
    void restartRemovesLeftoverDownloadsAndForeignFiles(@TempDir Path directory) throws IOException {
        Path inflight = directory.resolve("cache").resolve("inflight");
        Files.createDirectories(inflight);
        Files.writeString(inflight.resolve("abc-123.download"), "half");
        Path segments = segmentsOf(directory);
        Files.writeString(segments.resolve("notes.txt"), "foreign");
        Path outside = Files.writeString(segments.resolveSibling("0".repeat(64) + ".segment"), "of no replay");
        byte[] kept = bytes('k', 8);
        store(segments, kept, NOW);

        cache(directory, 1024L).close();

        try (var left = Files.list(inflight)) {
            assertEquals(0L, left.count());
        }
        assertFalse(Files.exists(segments.resolve("notes.txt")));
        assertFalse(Files.exists(outside));
        assertTrue(Files.exists(segments.resolve(sha256(kept) + ".segment")));
    }

    @Test
    void aSegmentFromBeforeTheRestartIsAHitWithoutFetching(@TempDir Path directory) throws IOException {
        byte[] content = bytes('h', 12);
        store(segmentsOf(directory), content, NOW - 5_000L);
        ArtifactFile artifact = artifact(content);

        DiskSegmentCache cache = cache(directory, 1024L);
        CacheEntryLease lease = cache.ensureAvailable(replay(artifact), ref(artifact));

        assertFalse(lease.fetched());
        lease.close();
        cache.close();
    }

    @Test
    void aHitKeepsItsRecencyOnTheFile(@TempDir Path directory) throws IOException {
        byte[] content = bytes('r', 12);
        Path file = store(segmentsOf(directory), content, NOW - 5_000L);
        ArtifactFile artifact = artifact(content);

        DiskSegmentCache cache = cache(directory, 1024L);
        cache.ensureAvailable(replay(artifact), ref(artifact)).close();

        assertTrue(Files.getLastModifiedTime(file).toMillis() > NOW - 5_000L);
        cache.close();
    }

    @Test
    void aFileAppearingAfterTheStartIsNotAdopted(@TempDir Path directory) throws IOException {
        DiskSegmentCache cache = cache(directory, 1024L);
        byte[] content = bytes('l', 12);
        store(segmentsOf(directory), content, NOW);
        ArtifactFile artifact = artifact(content);

        // The lookup goes to the storage, which this test leaves empty.
        assertThrows(ReplayStorageException.class, () -> cache.ensureAvailable(replay(artifact), ref(artifact)));
        cache.close();
    }

    @Test
    void callersOfOneSegmentShareItsDownload(@TempDir Path directory) throws Exception {
        byte[] content = bytes('s', 12);
        ArtifactFile artifact = artifact(content);
        SlowStorage storage = new SlowStorage(content);
        DiskSegmentCache cache = cache(directory, 1024L, storage);
        ReplayArtifactReader.VerifiedReplay replay = replay(artifact, storage);
        List<FutureTask<CacheEntryLease>> callers = new ArrayList<>();
        for (int caller = 0; caller < 3; caller++) {
            FutureTask<CacheEntryLease> task = new FutureTask<>(() -> cache.ensureAvailable(replay, ref(artifact)));
            callers.add(task);
            Thread.startVirtualThread(task);
        }
        assertTrue(storage.begun.tryAcquire(10L, TimeUnit.SECONDS));

        storage.proceed.release(3);

        for (FutureTask<CacheEntryLease> caller : callers) {
            CacheEntryLease lease = caller.get(10L, TimeUnit.SECONDS);
            assertArrayEquals(content, Files.readAllBytes(lease.path()));
            lease.close();
        }
        assertEquals(1, storage.fetches.get());
        cache.close();
    }

    @Test
    void anInterruptedDownloadIsTakenOverByWhoeverWaitsForIt(@TempDir Path directory) throws Exception {
        byte[] content = bytes('i', 12);
        ArtifactFile artifact = artifact(content);
        SlowStorage storage = new SlowStorage(content);
        DiskSegmentCache cache = cache(directory, 1024L, storage);
        ReplayArtifactReader.VerifiedReplay replay = replay(artifact, storage);
        FutureTask<CacheEntryLease> leaving = new FutureTask<>(() -> cache.ensureAvailable(replay, ref(artifact)));
        Thread leavingThread = Thread.startVirtualThread(leaving);
        assertTrue(storage.begun.tryAcquire(10L, TimeUnit.SECONDS));
        FutureTask<CacheEntryLease> staying = new FutureTask<>(() -> cache.ensureAvailable(replay, ref(artifact)));
        Thread.startVirtualThread(staying);

        leavingThread.interrupt();
        assertThrows(ExecutionException.class, () -> leaving.get(10L, TimeUnit.SECONDS));
        storage.proceed.release();

        try (CacheEntryLease lease = staying.get(10L, TimeUnit.SECONDS)) {
            assertArrayEquals(content, Files.readAllBytes(lease.path()));
        }
        cache.close();
    }

    @Test
    void aDamagedFileIsFetchedAgain(@TempDir Path directory) throws IOException {
        byte[] content = bytes('v', 12);
        Files.writeString(segmentsOf(directory).resolve(sha256(content) + ".segment"), "damaged");
        SlowStorage storage = new SlowStorage(content);
        storage.proceed.release();
        DiskSegmentCache cache = cache(directory, 1024L, storage);
        ArtifactFile artifact = artifact(content);

        try (CacheEntryLease lease = cache.ensureAvailable(replay(artifact, storage), ref(artifact))) {
            assertArrayEquals(content, Files.readAllBytes(lease.path()));
        }

        assertEquals(1, storage.fetches.get());
        cache.close();
    }

    @Test
    void aSegmentInUseIsNotEvictedAndOneWithoutRoomLivesAsLongAsItsLease(@TempDir Path directory)
            throws IOException {
        byte[] kept = bytes('a', 4);
        byte[] other = bytes('b', 4);
        store(segmentsOf(directory), kept, NOW);
        SlowStorage storage = new SlowStorage(other);
        storage.proceed.release();
        DiskSegmentCache cache = cache(directory, 4L, storage);

        CacheEntryLease inUse = cache.ensureAvailable(replay(artifact(kept), storage), ref(artifact(kept)));
        CacheEntryLease without = cache.ensureAvailable(replay(artifact(other), storage), ref(artifact(other)));

        assertTrue(Files.exists(inUse.path()));
        assertFalse(without.cached());
        assertTrue(Files.exists(without.path()));
        without.close();
        assertFalse(Files.exists(without.path()));
        inUse.close();
        cache.close();
    }

    @Test
    void aDeletedReplayLeavesNothingAndOthersStay(@TempDir Path directory) throws IOException {
        ReplayId other = ReplayId.parse("44444444-4444-4444-4444-444444444444");
        byte[] first = bytes('a', 10);
        byte[] second = bytes('b', 10);
        store(segmentsOf(directory), first, NOW);
        store(segmentsOf(directory), second, NOW);
        Path kept = store(segmentsOf(directory, other), first, NOW);
        DiskSegmentCache cache = cache(directory, 1024L);
        assertEquals(Set.of(REPLAY_ID, other), cache.replays());

        cache.drop(REPLAY_ID);

        assertEquals(Set.of(other), cache.replays());
        assertFalse(Files.exists(directory.resolve("cache/segments").resolve(REPLAY_ID.toString())));
        assertTrue(Files.exists(kept));
        cache.close();
    }

    @Test
    void aSegmentOfADeletedReplayThatIsReadGoesWhenItIsReleased(@TempDir Path directory) throws IOException {
        byte[] content = bytes('r', 10);
        Path file = store(segmentsOf(directory), content, NOW);
        DiskSegmentCache cache = cache(directory, 1024L);
        CacheEntryLease reading = cache.ensureAvailable(replay(artifact(content)), ref(artifact(content)));

        cache.drop(REPLAY_ID);

        assertTrue(Files.exists(file));
        reading.close();
        assertFalse(Files.exists(file.getParent()));
        cache.close();
    }

    @Test
    void aSegmentFetchedAgainKeepsItsFileWhenTheEarlierReaderLeaves(@TempDir Path directory) throws IOException {
        byte[] content = bytes('g', 10);
        ArtifactFile artifact = artifact(content);
        SlowStorage storage = new SlowStorage(content);
        storage.proceed.release(2);
        DiskSegmentCache cache = cache(directory, 1024L, storage);
        CacheEntryLease earlier = cache.ensureAvailable(replay(artifact, storage), ref(artifact));
        cache.drop(REPLAY_ID);
        CacheEntryLease again = cache.ensureAvailable(replay(artifact, storage), ref(artifact));

        earlier.close();

        assertArrayEquals(content, Files.readAllBytes(again.path()));
        again.close();
        cache.close();
    }

    @Test
    void theRoomOfADeletedReplayIsFreeAgain(@TempDir Path directory) throws IOException {
        byte[] deleted = bytes('d', 10);
        byte[] next = bytes('n', 10);
        store(segmentsOf(directory), deleted, NOW);
        SlowStorage storage = new SlowStorage(next);
        storage.proceed.release();
        DiskSegmentCache cache = cache(directory, 10L, storage);

        cache.drop(REPLAY_ID);

        try (CacheEntryLease lease = cache.ensureAvailable(replay(artifact(next), storage), ref(artifact(next)))) {
            assertTrue(lease.cached());
        }
        cache.close();
    }

    private static DiskSegmentCache cache(Path directory, long maxBytes) {
        return cache(directory, maxBytes, new NoStorage());
    }

    private static DiskSegmentCache cache(Path directory, long maxBytes, ReplayStorage storage) {
        ReplayArtifactReader reader = new ReplayArtifactReader(
                FakeStorage.only(storage),
                ReplayCatalogStub.empty(),
                new ReplayManifestCodec(),
                new ArtifactIntegrityVerifier(),
                directory.resolve("reader-work"));
        return new DiskSegmentCache(directory.resolve("cache"), maxBytes, reader);
    }

    private static Path segmentsOf(Path directory) throws IOException {
        return segmentsOf(directory, REPLAY_ID);
    }

    private static Path segmentsOf(Path directory, ReplayId replay) throws IOException {
        return Files.createDirectories(directory.resolve("cache").resolve("segments").resolve(replay.toString()));
    }

    private static Path store(Path segments, byte[] content, long modifiedMillis) throws IOException {
        Path file = segments.resolve(sha256(content) + ".segment");
        Files.write(file, content);
        Files.setLastModifiedTime(file, FileTime.fromMillis(modifiedMillis));
        return file;
    }

    private static byte[] bytes(char fill, int length) {
        byte[] content = new byte[length];
        java.util.Arrays.fill(content, (byte) fill);
        return content;
    }

    private static ArtifactFile artifact(byte[] content) {
        return new ArtifactFile(
                ArtifactType.SEGMENT, "tracks/0/segments/00000000.segment", content.length, sha256(content));
    }

    private static SegmentCache.SegmentRef ref(ArtifactFile artifact) {
        return new SegmentCache.SegmentRef(0, artifact, 0L, 1L);
    }

    private static ReplayArtifactReader.VerifiedReplay replay(ArtifactFile artifact) {
        return replay(artifact, new NoStorage());
    }

    private static ReplayArtifactReader.VerifiedReplay replay(ArtifactFile artifact, ReplayStorage storage) {
        List<ArtifactFile> files = new ArrayList<>(List.of(artifact));
        files.add(new ArtifactFile(ArtifactType.INDEX, "tracks/0/index.bin", 1L, "0".repeat(64)));
        ReplayManifest manifest = ReplayManifest.of(
                REPLAY_ID.toString(), "paper-26.2", 0, StubReplayPackets.NO_NUMBERS, 1, 4_000_000_000L,
                BarrierTimeline.ofTimes(List.of(0L)), List.of(new GlobalTrack(new TrackId(0))), files);
        return new ReplayArtifactReader.VerifiedReplay(REPLAY_ID, manifest, storage, Instant.EPOCH);
    }

    private static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException exception) {
            throw new AssertionError(exception);
        }
    }

    /** A storage that holds nothing, so a lookup that reaches it shows in the failure. */
    private static class NoStorage extends FakeStorage {
        @Override
        public Path fetch(ReplayId replayId, ArtifactKey key, Optional<ByteRange> range, Path target)
                throws IOException {
            throw new IOException("NoStorage");
        }
    }

    /** A storage whose downloads end when the test allows one. */
    private static final class SlowStorage extends NoStorage {
        private final byte[] content;
        private final Semaphore begun = new Semaphore(0);
        private final Semaphore proceed = new Semaphore(0);
        private final AtomicInteger fetches = new AtomicInteger();

        private SlowStorage(byte[] content) {
            this.content = content;
        }

        @Override
        public Path fetch(ReplayId replayId, ArtifactKey key, Optional<ByteRange> range, Path target)
                throws IOException {
            fetches.incrementAndGet();
            begun.release();
            try {
                proceed.acquire();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new InterruptedIOException();
            }
            return Files.write(target, content);
        }
    }
}
