package dev.voldechse.replayframework.core.playback.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.api.failure.ReplayStorageException;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.core.artifact.ArtifactIntegrityVerifier;
import dev.voldechse.replayframework.core.artifact.ReplayArtifactReader;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.manifest.ReplayManifest.ArtifactFile;
import dev.voldechse.replayframework.format.manifest.ReplayManifest.ArtifactType;
import dev.voldechse.replayframework.format.manifest.ReplayManifestCodec;
import dev.voldechse.replayframework.format.track.GlobalTrack;
import dev.voldechse.replayframework.format.track.TrackId;
import dev.voldechse.replayframework.storage.ArtifactKey;
import dev.voldechse.replayframework.storage.ByteRange;
import dev.voldechse.replayframework.storage.ReplayStorage;
import dev.voldechse.replayframework.storage.StagingReplay;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The cache takes its contents from the disk when it is created and never from a later lookup. */
class DiskSegmentCacheTest {
    private static final Executor DIRECT = Runnable::run;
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
        byte[] kept = bytes('k', 8);
        store(segments, kept, NOW);

        cache(directory, 1024L).close();

        try (var left = Files.list(inflight)) {
            assertEquals(0L, left.count());
        }
        assertFalse(Files.exists(segments.resolve("notes.txt")));
        assertTrue(Files.exists(segments.resolve(sha256(kept) + ".segment")));
    }

    @Test
    void aSegmentFromBeforeTheRestartIsAHitWithoutFetching(@TempDir Path directory) throws IOException {
        byte[] content = bytes('h', 12);
        store(segmentsOf(directory), content, NOW - 5_000L);
        ArtifactFile artifact = artifact(content);

        DiskSegmentCache cache = cache(directory, 1024L);
        CacheEntryLease lease = cache.ensureAvailable(replay(artifact), ref(artifact))
                .toCompletableFuture().join();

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
        cache.ensureAvailable(replay(artifact), ref(artifact)).toCompletableFuture().join().close();

        assertTrue(Files.getLastModifiedTime(file).toMillis() > NOW - 5_000L);
        cache.close();
    }

    @Test
    void aFileAppearingAfterTheStartIsNotAdopted(@TempDir Path directory) throws IOException {
        DiskSegmentCache cache = cache(directory, 1024L);
        byte[] content = bytes('l', 12);
        store(segmentsOf(directory), content, NOW);
        ArtifactFile artifact = artifact(content);

        CompletionException failure = assertThrows(CompletionException.class, () -> cache
                .ensureAvailable(replay(artifact), ref(artifact)).toCompletableFuture().join());

        // The lookup went to the storage, which this test leaves empty.
        assertInstanceOf(ReplayStorageException.class, failure.getCause());
        cache.close();
    }

    private static DiskSegmentCache cache(Path directory, long maxBytes) {
        ReplayArtifactReader reader = new ReplayArtifactReader(
                new NoStorage(),
                new ReplayManifestCodec(),
                new ArtifactIntegrityVerifier(),
                DIRECT,
                directory.resolve("reader-work"));
        return new DiskSegmentCache(directory.resolve("cache"), maxBytes, reader, DIRECT);
    }

    private static Path segmentsOf(Path directory) throws IOException {
        return Files.createDirectories(directory.resolve("cache").resolve("segments"));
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
        List<ArtifactFile> files = new ArrayList<>(List.of(artifact));
        files.add(new ArtifactFile(ArtifactType.INDEX, "tracks/0/index.bin", 1L, "0".repeat(64)));
        ReplayManifest manifest = ReplayManifest.of(
                REPLAY_ID.toString(), "paper-26.2", 0, "fingerprint", 1, 4_000_000_000L,
                BarrierTimeline.ofTimes(List.of(0L)), List.of(new GlobalTrack(new TrackId(0))), files);
        return new ReplayArtifactReader.VerifiedReplay(REPLAY_ID, manifest);
    }

    private static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException exception) {
            throw new AssertionError(exception);
        }
    }

    /** A storage that holds nothing, so a lookup that reaches it shows in the failure. */
    private static final class NoStorage implements ReplayStorage {
        @Override
        public CompletionStage<StagingReplay> stage(ReplayId replayId) {
            return CompletableFuture.failedFuture(new UnsupportedOperationException());
        }

        @Override
        public CompletionStage<Void> put(StagingReplay staging, ArtifactKey key, Path source) {
            return CompletableFuture.failedFuture(new UnsupportedOperationException());
        }

        @Override
        public CompletionStage<Void> publish(StagingReplay staging) {
            return CompletableFuture.failedFuture(new UnsupportedOperationException());
        }

        @Override
        public CompletionStage<Path> fetch(
                ReplayId replayId, ArtifactKey key, Optional<ByteRange> range, Path target) {
            return CompletableFuture.failedFuture(new IllegalStateException("NoStorage"));
        }

        @Override
        public CompletionStage<Boolean> exists(ReplayId replayId, ArtifactKey key) {
            return CompletableFuture.completedFuture(false);
        }

        @Override
        public CompletionStage<Void> delete(ReplayId replayId) {
            return CompletableFuture.completedFuture(null);
        }
    }
}
