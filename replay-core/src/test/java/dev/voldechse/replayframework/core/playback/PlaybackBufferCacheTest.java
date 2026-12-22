package dev.voldechse.replayframework.core.playback;

import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.playback.PlaybackBufferOptions;
import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.core.artifact.ArtifactIntegrityVerifier;
import dev.voldechse.replayframework.core.artifact.ReplayArtifactReader;
import dev.voldechse.replayframework.core.playback.buffer.PlaybackBuffer;
import dev.voldechse.replayframework.core.playback.buffer.PrefetchPlanner;
import dev.voldechse.replayframework.core.playback.cache.CacheEntryLease;
import dev.voldechse.replayframework.core.playback.cache.DiskSegmentCache;
import dev.voldechse.replayframework.core.playback.cache.MemoryBudget;
import dev.voldechse.replayframework.core.playback.cache.MemoryPacketBuffer;
import dev.voldechse.replayframework.core.playback.cache.SegmentCache;
import dev.voldechse.replayframework.core.playback.metrics.PlaybackObserver;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.PacketPhase;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.manifest.ReplayManifest.ArtifactFile;
import dev.voldechse.replayframework.format.manifest.ReplayManifest.ArtifactType;
import dev.voldechse.replayframework.format.segment.ReplaySegmentWriter;
import dev.voldechse.replayframework.format.segment.ReplaySegmentReader;
import dev.voldechse.replayframework.format.track.GlobalTrack;
import dev.voldechse.replayframework.format.track.TrackId;
import dev.voldechse.replayframework.format.track.TrackSpec;
import dev.voldechse.replayframework.storage.ArtifactKey;
import dev.voldechse.replayframework.storage.ByteRange;
import dev.voldechse.replayframework.storage.ReplayStorage;
import dev.voldechse.replayframework.storage.StagingReplay;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PlaybackBufferCacheTest {

    private static final TrackSpec GLOBAL = new GlobalTrack(new TrackId(0));

    private static List<ArtifactFile> withIndex(List<ArtifactFile> artifacts) {
        List<ArtifactFile> files = new ArrayList<>(artifacts);
        files.add(new ArtifactFile(ArtifactType.INDEX, "tracks/0/index.bin", 1L, "0".repeat(64)));
        return files;
    }

    private static final ReplayId REPLAY_ID = ReplayId.parse(
            "22222222-2222-2222-2222-222222222222");
    private static final Executor DIRECT_EXECUTOR = Runnable::run;

    @Test
    void concurrentSameDigestRequestsShareOneFetch(@TempDir Path temporaryDirectory)
            throws IOException {
        byte[] segmentBytes = "shared-segment".getBytes();
        ArtifactFile artifact = segmentArtifact(segmentBytes, 0);
        ReplayArtifactReader.VerifiedReplay replay = verifiedReplay(artifact);
        CountingStorage storage = new CountingStorage();
        storage.artifacts.put(artifact.path(), segmentBytes);
        storage.fetchGate = new CompletableFuture<>();
        ReplayArtifactReader reader = reader(storage, temporaryDirectory, DIRECT_EXECUTOR);
        DiskSegmentCache cache = new DiskSegmentCache(
                temporaryDirectory.resolve("cache"),
                1024L,
                reader,
                DIRECT_EXECUTOR);
        SegmentCache.SegmentRef segment = new SegmentCache.SegmentRef(
                0,
                artifact,
                0L,
                1L);

        CompletionStage<CacheEntryLease> first = cache.ensureAvailable(replay, segment);
        CompletionStage<CacheEntryLease> second = cache.ensureAvailable(replay, segment);

        assertEquals(1, storage.fetchCount.get());
        storage.fetchGate.complete(null);
        CacheEntryLease firstLease = first.toCompletableFuture().join();
        CacheEntryLease secondLease = second.toCompletableFuture().join();
        assertEquals(firstLease.path(), secondLease.path());
        firstLease.close();
        secondLease.close();
        cache.close();
    }

    @Test
    void corruptHitIsRefetched(@TempDir Path temporaryDirectory) throws IOException {
        byte[] segmentBytes = "valid-segment".getBytes();
        ArtifactFile artifact = segmentArtifact(segmentBytes, 0);
        ReplayArtifactReader.VerifiedReplay replay = verifiedReplay(artifact);
        CountingStorage storage = new CountingStorage();
        storage.artifacts.put(artifact.path(), segmentBytes);
        ReplayArtifactReader reader = reader(storage, temporaryDirectory, DIRECT_EXECUTOR);
        Path segmentsRoot = temporaryDirectory.resolve("cache").resolve("segments");
        Files.createDirectories(segmentsRoot);
        Files.writeString(segmentsRoot.resolve(artifact.sha256() + ".segment"), "corrupt");
        DiskSegmentCache cache = new DiskSegmentCache(
                temporaryDirectory.resolve("cache"),
                1024L,
                reader,
                DIRECT_EXECUTOR);

        CacheEntryLease lease = cache.ensureAvailable(
                        replay,
                        new SegmentCache.SegmentRef(0, artifact, 0L, 1L))
                .toCompletableFuture()
                .join();

        assertEquals(1, storage.fetchCount.get());
        assertArrayEquals(segmentBytes, Files.readAllBytes(lease.path()));
        lease.close();
        cache.close();
    }

    @Test
    void leasedEntryIsNotEvicted(@TempDir Path temporaryDirectory) throws IOException {
        byte[] firstBytes = "aaaa".getBytes();
        byte[] secondBytes = "bbbb".getBytes();
        ArtifactFile firstArtifact = segmentArtifact(firstBytes, 0);
        ArtifactFile secondArtifact = segmentArtifact(secondBytes, 1);
        ReplayArtifactReader.VerifiedReplay firstReplay = verifiedReplay(firstArtifact);
        ReplayArtifactReader.VerifiedReplay secondReplay = verifiedReplay(secondArtifact);
        CountingStorage storage = new CountingStorage();
        storage.artifacts.put(firstArtifact.path(), firstBytes);
        storage.artifacts.put(secondArtifact.path(), secondBytes);
        ReplayArtifactReader reader = reader(storage, temporaryDirectory, DIRECT_EXECUTOR);
        DiskSegmentCache cache = new DiskSegmentCache(
                temporaryDirectory.resolve("cache"),
                firstBytes.length,
                reader,
                DIRECT_EXECUTOR);

        CacheEntryLease firstLease = cache.ensureAvailable(
                        firstReplay,
                        new SegmentCache.SegmentRef(0, firstArtifact, 0L, 1L))
                .toCompletableFuture()
                .join();
        CacheEntryLease secondLease = cache.ensureAvailable(
                        secondReplay,
                        new SegmentCache.SegmentRef(1, secondArtifact, 1L, 2L))
                .toCompletableFuture()
                .join();

        assertTrue(Files.exists(firstLease.path()));
        assertFalse(secondLease.cached());
        firstLease.close();
        secondLease.close();
        cache.close();
    }

    @Test
    void oversizedSegmentUsesEphemeralLease(@TempDir Path temporaryDirectory)
            throws IOException {
        byte[] segmentBytes = "larger-than-cache".getBytes();
        ArtifactFile artifact = segmentArtifact(segmentBytes, 0);
        ReplayArtifactReader.VerifiedReplay replay = verifiedReplay(artifact);
        CountingStorage storage = new CountingStorage();
        storage.artifacts.put(artifact.path(), segmentBytes);
        ReplayArtifactReader reader = reader(storage, temporaryDirectory, DIRECT_EXECUTOR);
        DiskSegmentCache cache = new DiskSegmentCache(
                temporaryDirectory.resolve("cache"),
                segmentBytes.length - 1L,
                reader,
                DIRECT_EXECUTOR);

        CacheEntryLease lease = cache.ensureAvailable(
                        replay,
                        new SegmentCache.SegmentRef(0, artifact, 0L, 1L))
                .toCompletableFuture()
                .join();
        Path ephemeralPath = lease.path();

        assertFalse(lease.cached());
        assertTrue(Files.exists(ephemeralPath));
        lease.close();
        assertFalse(Files.exists(ephemeralPath));
        cache.close();
    }

    @Test
    void memoryBufferHonorsWindowAndBudget() {
        RawPacketFrame first = frame(0L, 1);
        RawPacketFrame middle = frame(1L, 2);
        RawPacketFrame last = frame(2L, 3);
        MemoryPacketBuffer buffer = new MemoryPacketBuffer(2L * (MemoryPacketBuffer.FRAME_OVERHEAD_BYTES + 1L));
        buffer.retain(Duration.ofNanos(1L), Duration.ZERO, Duration.ofNanos(1L));

        buffer.addAll(List.of(first, middle, last));

        assertEquals(List.of(middle, last), buffer.framesBetween(
                Duration.ZERO,
                Duration.ofNanos(3L)));
        assertEquals(2L * (MemoryPacketBuffer.FRAME_OVERHEAD_BYTES + 1L), buffer.accountedBytes());
        byte[] originalPayload = middle.payload().toByteArray();
        originalPayload[0] = 99;
        assertEquals(2, middle.payload().toByteArray()[0]);
        assertThrows(
                MemoryPacketBuffer.MemoryBufferCapacityException.class,
                () -> buffer.addAll(List.of(new RawPacketFrame(
                        3L,
                        1L,
                        4,
                        PacketPhase.PLAY,
                        1,
                        PacketPayload.copyOf(new byte[100])))));
    }

    @Test
    void memoryBufferEvictsCompleteLocatedSegments() {
        long frameBytes = MemoryPacketBuffer.FRAME_OVERHEAD_BYTES + 1L;
        MemoryPacketBuffer buffer = new MemoryPacketBuffer(3L * frameBytes);
        buffer.addSegment(
                0,
                List.of(frame(0L, 1), frame(1L, 2)),
                List.of(0L, 1L));

        buffer.addSegment(
                1,
                List.of(frame(10L, 3), frame(11L, 4)),
                List.of(0L, 1L));

        assertEquals(Set.of(1), buffer.residentSegmentOrdinals());
        assertEquals(List.of(frame(10L, 3), frame(11L, 4)), buffer.framesBetween(
                Duration.ZERO,
                Duration.ofNanos(12L)));
    }

    @Test
    void memoryBufferRejectsSegmentLargerThanBudget() {
        long frameBytes = MemoryPacketBuffer.FRAME_OVERHEAD_BYTES + 1L;
        MemoryPacketBuffer buffer = new MemoryPacketBuffer(frameBytes);

        assertThrows(
                MemoryPacketBuffer.MemoryBufferCapacityException.class,
                () -> buffer.addSegment(
                        0,
                        List.of(frame(0L, 1), frame(1L, 2)),
                        List.of(0L, 1L)));
        assertTrue(buffer.residentSegmentOrdinals().isEmpty());
        assertEquals(0L, buffer.accountedBytes());
    }

    @Test
    void plannerScalesSpeedAndPrioritizesDirection() {
        List<SegmentCache.SegmentRef> segments = List.of(
                segmentRef(0, 0L, 1_000_000_000L, 10),
                segmentRef(1, 1_000_000_000L, 2_000_000_000L, 10),
                segmentRef(2, 2_000_000_000L, 3_000_000_000L, 10),
                segmentRef(3, 3_000_000_000L, 4_000_000_000L, 10));
        PlaybackBufferOptions options = PlaybackBufferOptions.builder()
                .preloadAhead(Duration.ofSeconds(1L))
                .retainBehind(Duration.ofSeconds(1L))
                .minimumResumeBuffer(Duration.ofMillis(500L))
                .diskBudgetBytes(100L)
                .build();
        PrefetchPlanner planner = new PrefetchPlanner();

        PrefetchPlanner.Plan normal = planner.plan(
                Duration.ofSeconds(1L),
                Duration.ofSeconds(4L),
                PlaybackSpeed.NORMAL,
                PrefetchPlanner.Direction.FORWARD,
                segments,
                options);
        PrefetchPlanner.Plan quadruple = planner.plan(
                Duration.ofSeconds(1L),
                Duration.ofSeconds(4L),
                PlaybackSpeed.QUADRUPLE,
                PrefetchPlanner.Direction.FORWARD,
                segments,
                options);
        PrefetchPlanner.Plan backward = planner.plan(
                Duration.ofSeconds(2L),
                Duration.ofSeconds(4L),
                PlaybackSpeed.NORMAL,
                PrefetchPlanner.Direction.BACKWARD,
                segments,
                options);

        assertTrue(quadruple.endNanos() > normal.endNanos());
        assertEquals(0, backward.segments().getFirst().ordinal());
        assertTrue(backward.minimumResumeSatisfied());
    }

    @Test
    void playbackBufferLoadsAndReportsProgress(@TempDir Path temporaryDirectory)
            throws IOException {
        List<RawPacketFrame> frames = List.of(frame(0L, 1), frame(1_000_000_000L, 2));
        byte[] segmentBytes = writeSegment(temporaryDirectory, frames);
        ArtifactFile artifact = segmentArtifact(segmentBytes, 0);
        ReplayArtifactReader.VerifiedReplay replay = verifiedReplay(artifact);
        CountingStorage storage = new CountingStorage();
        storage.artifacts.put(artifact.path(), segmentBytes);
        ReplayArtifactReader reader = reader(storage, temporaryDirectory, DIRECT_EXECUTOR);
        DiskSegmentCache cache = new DiskSegmentCache(
                temporaryDirectory.resolve("cache"),
                1024L * 1024L,
                reader,
                DIRECT_EXECUTOR);
        PlaybackBufferOptions options = PlaybackBufferOptions.builder()
                .preloadAhead(Duration.ofSeconds(2L))
                .minimumResumeBuffer(Duration.ofMillis(1L))
                .memoryBudgetBytes(1024L * 1024L)
                .diskBudgetBytes(1024L * 1024L)
                .build();
        PlaybackBuffer buffer = new PlaybackBuffer(
                replay,
                List.of(new SegmentCache.SegmentRef(
                        0,
                        artifact,
                        0L,
                        1_000_000_000L)),
                GLOBAL,
                reader,
                cache,
                new ReplaySegmentReader(),
                options,
                DIRECT_EXECUTOR);

        PlaybackBuffer.BufferProgress progress = buffer.ensureAvailable(
                        Duration.ZERO,
                        PlaybackSpeed.NORMAL,
                        PrefetchPlanner.Direction.FORWARD)
                .toCompletableFuture()
                .join();

        assertEquals(frames, buffer.framesBetween(
                        Duration.ZERO,
                        Duration.ofSeconds(2L))
                .toCompletableFuture()
                .join());
        // A seek to the very end reads up to just after the replay duration.
        assertEquals(List.of(frames.getLast()), buffer.framesBetween(
                        Duration.ofSeconds(1L),
                        Duration.ofNanos(4_000_000_001L))
                .toCompletableFuture()
                .join());
        assertThrows(java.util.concurrent.CompletionException.class, () -> buffer.framesBetween(
                        Duration.ZERO,
                        Duration.ofNanos(4_000_000_002L))
                .toCompletableFuture()
                .join());
        assertTrue(progress.bufferedAhead().compareTo(Duration.ZERO) > 0);
        assertTrue(progress.memoryBytes() > 0L);
        assertTrue(progress.minimumResumeSatisfied());
        buffer.close();
        cache.close();
    }

    @Test
    void prefetchedSegmentRetainsFramesBeyondExactTimeWindow(
            @TempDir Path temporaryDirectory) throws IOException {
        List<RawPacketFrame> firstFrames = List.of(
                frame(0L, 1),
                frame(1_000_000_000L, 2));
        List<RawPacketFrame> secondFrames = List.of(
                frame(2_000_000_000L, 3),
                frame(3_000_000_000L, 4),
                frame(4_000_000_000L, 5));
        byte[] firstBytes = writeSegment(temporaryDirectory, firstFrames);
        byte[] secondBytes = writeSegment(temporaryDirectory, secondFrames);
        ArtifactFile firstArtifact = segmentArtifact(firstBytes, 0);
        ArtifactFile secondArtifact = segmentArtifact(secondBytes, 1);
        ReplayArtifactReader.VerifiedReplay replay = verifiedReplay(
                List.of(firstArtifact, secondArtifact),
                Duration.ofSeconds(5L));
        CountingStorage storage = new CountingStorage();
        storage.artifacts.put(firstArtifact.path(), firstBytes);
        storage.artifacts.put(secondArtifact.path(), secondBytes);
        ReplayArtifactReader reader = reader(storage, temporaryDirectory, DIRECT_EXECUTOR);
        DiskSegmentCache cache = new DiskSegmentCache(
                temporaryDirectory.resolve("cache"),
                1024L * 1024L,
                reader,
                DIRECT_EXECUTOR);
        PlaybackBuffer buffer = new PlaybackBuffer(
                replay,
                List.of(
                        new SegmentCache.SegmentRef(
                                0, firstArtifact, 0L, 1_000_000_000L),
                        new SegmentCache.SegmentRef(
                                1, secondArtifact, 2_000_000_000L, 4_000_000_000L)),
                GLOBAL,
                reader,
                cache,
                new ReplaySegmentReader(),
                PlaybackBufferOptions.builder()
                        .preloadAhead(Duration.ofSeconds(2L))
                        .retainBehind(Duration.ofSeconds(1L))
                        .minimumResumeBuffer(Duration.ofMillis(500L))
                        .memoryBudgetBytes(1024L * 1024L)
                        .diskBudgetBytes(1024L * 1024L)
                        .build(),
                DIRECT_EXECUTOR);

        buffer.ensureAvailable(
                        Duration.ofSeconds(1L),
                        PlaybackSpeed.NORMAL,
                        PrefetchPlanner.Direction.FORWARD)
                .toCompletableFuture()
                .join();

        assertEquals(2, storage.fetchCount.get());
        assertEquals(List.of(secondFrames.getLast()), buffer.framesBetween(
                        Duration.ofMillis(3_500L),
                        Duration.ofMillis(4_500L))
                .toCompletableFuture()
                .join());
        assertEquals(2, storage.fetchCount.get());
        buffer.close();
        cache.close();
    }

    @Test
    void budgetEvictedSegmentIsReloadedBeforeFramesAreReturned(
            @TempDir Path temporaryDirectory) throws IOException {
        ReportingObserver observer = new ReportingObserver();
        List<RawPacketFrame> firstFrames = List.of(
                frame(0L, 1),
                frame(1_000_000_000L, 2));
        List<RawPacketFrame> secondFrames = List.of(
                frame(2_000_000_000L, 3),
                frame(3_000_000_000L, 4));
        byte[] firstBytes = writeSegment(temporaryDirectory, firstFrames);
        byte[] secondBytes = writeSegment(temporaryDirectory, secondFrames);
        ArtifactFile firstArtifact = segmentArtifact(firstBytes, 0);
        ArtifactFile secondArtifact = segmentArtifact(secondBytes, 1);
        ReplayArtifactReader.VerifiedReplay replay = verifiedReplay(
                List.of(firstArtifact, secondArtifact),
                Duration.ofSeconds(4L));
        CountingStorage storage = new CountingStorage();
        storage.artifacts.put(firstArtifact.path(), firstBytes);
        storage.artifacts.put(secondArtifact.path(), secondBytes);
        ReplayArtifactReader reader = reader(storage, temporaryDirectory, DIRECT_EXECUTOR);
        DiskSegmentCache cache = new DiskSegmentCache(
                temporaryDirectory.resolve("cache"),
                1024L * 1024L,
                reader,
                DIRECT_EXECUTOR);
        PlaybackBuffer buffer = new PlaybackBuffer(
                replay,
                List.of(
                        new SegmentCache.SegmentRef(
                                0, firstArtifact, 0L, 1_000_000_000L),
                        new SegmentCache.SegmentRef(
                                1, secondArtifact, 2_000_000_000L, 3_000_000_000L)),
                GLOBAL,
                reader,
                cache,
                new ReplaySegmentReader(),
                PlaybackBufferOptions.builder()
                        .preloadAhead(Duration.ofSeconds(2L))
                        .retainBehind(Duration.ofSeconds(1L))
                        .minimumResumeBuffer(Duration.ofMillis(500L))
                        .memoryBudgetBytes(3L * (MemoryPacketBuffer.FRAME_OVERHEAD_BYTES + 1L))
                        .diskBudgetBytes(1024L * 1024L)
                        .build(),
                DIRECT_EXECUTOR,
                new PlaybackBuffer.Shared(observer,
                        new MemoryBudget(3L * (MemoryPacketBuffer.FRAME_OVERHEAD_BYTES + 1L))));

        buffer.ensureAvailable(
                        Duration.ofSeconds(1L),
                        PlaybackSpeed.NORMAL,
                        PrefetchPlanner.Direction.FORWARD)
                .toCompletableFuture()
                .join();

        assertEquals(firstFrames, buffer.framesBetween(
                        Duration.ZERO,
                        Duration.ofMillis(1_500L))
                .toCompletableFuture()
                .join());
        assertEquals(secondFrames, buffer.framesBetween(
                        Duration.ofSeconds(2L),
                        Duration.ofMillis(3_500L))
                .toCompletableFuture()
                .join());
        assertEquals(2, storage.fetchCount.get());
        // #16: the budget holds one segment. The prefetched segment 1 does
        // not push out segment 0, which is played; it is dropped and loaded
        // again only when a query needs it, and then both stay.
        assertEquals(List.of("load 0 fetched", "load 1 fetched", "load 1 cached"), observer.reports);
        assertEquals(2, buffer.residency().segments());
        buffer.close();
        assertEquals(PlaybackObserver.Residency.EMPTY, buffer.residency());
        cache.close();
    }

    @Test
    void loadedAdjacentSegmentsCoverInitialAndQuietTimelineIntervals(
            @TempDir Path temporaryDirectory) throws IOException {
        byte[] firstBytes = writeSegment(temporaryDirectory, List.of(
                frame(30_000_000L, 1),
                frame(1_000_000_000L, 2)));
        byte[] secondBytes = writeSegment(temporaryDirectory, List.of(
                frame(2_000_000_000L, 3),
                frame(3_000_000_000L, 4)));
        ArtifactFile firstArtifact = segmentArtifact(firstBytes, 0);
        ArtifactFile secondArtifact = segmentArtifact(secondBytes, 1);
        ReplayArtifactReader.VerifiedReplay replay = verifiedReplay(
                List.of(firstArtifact, secondArtifact),
                Duration.ofSeconds(4L));
        CountingStorage storage = new CountingStorage();
        storage.artifacts.put(firstArtifact.path(), firstBytes);
        storage.artifacts.put(secondArtifact.path(), secondBytes);
        ReplayArtifactReader reader = reader(storage, temporaryDirectory, DIRECT_EXECUTOR);
        DiskSegmentCache cache = new DiskSegmentCache(
                temporaryDirectory.resolve("cache"),
                1024L * 1024L,
                reader,
                DIRECT_EXECUTOR);
        PlaybackBuffer buffer = new PlaybackBuffer(
                replay,
                List.of(
                        new SegmentCache.SegmentRef(
                                0, firstArtifact, 30_000_000L, 1_000_000_000L),
                        new SegmentCache.SegmentRef(
                                1, secondArtifact, 2_000_000_000L, 3_000_000_000L)),
                GLOBAL,
                reader,
                cache,
                new ReplaySegmentReader(),
                PlaybackBufferOptions.builder()
                        .preloadAhead(Duration.ofSeconds(4L))
                        .minimumResumeBuffer(Duration.ofSeconds(3L))
                        .memoryBudgetBytes(1024L * 1024L)
                        .diskBudgetBytes(1024L * 1024L)
                        .build(),
                DIRECT_EXECUTOR);

        PlaybackBuffer.BufferProgress initial = buffer.ensureAvailable(
                        Duration.ZERO,
                        PlaybackSpeed.NORMAL,
                        PrefetchPlanner.Direction.FORWARD)
                .toCompletableFuture()
                .join();
        PlaybackBuffer.BufferProgress quietGap = buffer.progress(Duration.ofMillis(1_500L));

        assertEquals(Duration.ofSeconds(4L), initial.bufferedAhead());
        assertTrue(initial.minimumResumeSatisfied());
        assertEquals(Duration.ofMillis(1_500L), quietGap.bufferedBehind());
        assertEquals(Duration.ofMillis(2_500L), quietGap.bufferedAhead());
        buffer.close();
        cache.close();
    }

    @Test
    void logicalCoverageStopsAtAnUnloadedSegment(@TempDir Path temporaryDirectory)
            throws IOException {
        byte[] firstBytes = writeSegment(temporaryDirectory, List.of(
                frame(30_000_000L, 1),
                frame(1_000_000_000L, 2)));
        byte[] secondBytes = writeSegment(temporaryDirectory, List.of(
                frame(2_000_000_000L, 3),
                frame(3_000_000_000L, 4)));
        ArtifactFile firstArtifact = segmentArtifact(firstBytes, 0);
        ArtifactFile secondArtifact = segmentArtifact(secondBytes, 1);
        ReplayArtifactReader.VerifiedReplay replay = verifiedReplay(
                List.of(firstArtifact, secondArtifact),
                Duration.ofSeconds(4L));
        CountingStorage storage = new CountingStorage();
        storage.artifacts.put(firstArtifact.path(), firstBytes);
        storage.artifacts.put(secondArtifact.path(), secondBytes);
        ReplayArtifactReader reader = reader(storage, temporaryDirectory, DIRECT_EXECUTOR);
        DiskSegmentCache cache = new DiskSegmentCache(
                temporaryDirectory.resolve("cache"),
                1024L * 1024L,
                reader,
                DIRECT_EXECUTOR);
        PlaybackBuffer buffer = new PlaybackBuffer(
                replay,
                List.of(
                        new SegmentCache.SegmentRef(
                                0, firstArtifact, 30_000_000L, 1_000_000_000L),
                        new SegmentCache.SegmentRef(
                                1, secondArtifact, 2_000_000_000L, 3_000_000_000L)),
                GLOBAL,
                reader,
                cache,
                new ReplaySegmentReader(),
                PlaybackBufferOptions.builder()
                        .minimumResumeBuffer(Duration.ofSeconds(1L))
                        .memoryBudgetBytes(1024L * 1024L)
                        .diskBudgetBytes(1024L * 1024L)
                        .build(),
                DIRECT_EXECUTOR);

        buffer.framesBetween(Duration.ZERO, Duration.ofNanos(1_000_000_001L))
                .toCompletableFuture()
                .join();
        PlaybackBuffer.BufferProgress quietGap = buffer.progress(Duration.ofMillis(1_500L));
        PlaybackBuffer.BufferProgress nextSegmentStart = buffer.progress(Duration.ofSeconds(2L));

        assertEquals(Duration.ofMillis(500L), quietGap.bufferedAhead());
        assertFalse(quietGap.minimumResumeSatisfied());
        assertEquals(Duration.ZERO, nextSegmentStart.bufferedAhead());
        buffer.close();
        cache.close();
    }

    @Test
    void loadedFinalSegmentCoversUntilReplayDuration(@TempDir Path temporaryDirectory)
            throws IOException {
        byte[] firstBytes = writeSegment(temporaryDirectory, List.of(
                frame(30_000_000L, 1),
                frame(1_000_000_000L, 2)));
        byte[] secondBytes = writeSegment(temporaryDirectory, List.of(
                frame(2_000_000_000L, 3),
                frame(3_000_000_000L, 4)));
        ArtifactFile firstArtifact = segmentArtifact(firstBytes, 0);
        ArtifactFile secondArtifact = segmentArtifact(secondBytes, 1);
        ReplayArtifactReader.VerifiedReplay replay = verifiedReplay(
                List.of(firstArtifact, secondArtifact),
                Duration.ofSeconds(4L));
        CountingStorage storage = new CountingStorage();
        storage.artifacts.put(firstArtifact.path(), firstBytes);
        storage.artifacts.put(secondArtifact.path(), secondBytes);
        ReplayArtifactReader reader = reader(storage, temporaryDirectory, DIRECT_EXECUTOR);
        DiskSegmentCache cache = new DiskSegmentCache(
                temporaryDirectory.resolve("cache"),
                1024L * 1024L,
                reader,
                DIRECT_EXECUTOR);
        PlaybackBuffer buffer = new PlaybackBuffer(
                replay,
                List.of(
                        new SegmentCache.SegmentRef(
                                0, firstArtifact, 30_000_000L, 1_000_000_000L),
                        new SegmentCache.SegmentRef(
                                1, secondArtifact, 2_000_000_000L, 3_000_000_000L)),
                GLOBAL,
                reader,
                cache,
                new ReplaySegmentReader(),
                PlaybackBufferOptions.builder()
                        .memoryBudgetBytes(1024L * 1024L)
                        .diskBudgetBytes(1024L * 1024L)
                        .build(),
                DIRECT_EXECUTOR);

        buffer.framesBetween(Duration.ofSeconds(2L), Duration.ofNanos(3_000_000_001L))
                .toCompletableFuture()
                .join();
        PlaybackBuffer.BufferProgress progress = buffer.progress(Duration.ofMillis(2_500L));

        assertEquals(Duration.ofMillis(500L), progress.bufferedBehind());
        assertEquals(Duration.ofMillis(1_500L), progress.bufferedAhead());
        buffer.close();
        cache.close();
    }

    @Test
    void failedDecodeDoesNotPublishPartialFrames(@TempDir Path temporaryDirectory)
            throws IOException {
        byte[] invalidSegment = "not-a-segment".getBytes();
        ArtifactFile artifact = segmentArtifact(invalidSegment, 0);
        ReplayArtifactReader.VerifiedReplay replay = verifiedReplay(artifact);
        CountingStorage storage = new CountingStorage();
        storage.artifacts.put(artifact.path(), invalidSegment);
        ReplayArtifactReader reader = reader(storage, temporaryDirectory, DIRECT_EXECUTOR);
        DiskSegmentCache cache = new DiskSegmentCache(
                temporaryDirectory.resolve("cache"),
                1024L,
                reader,
                DIRECT_EXECUTOR);
        PlaybackBuffer buffer = new PlaybackBuffer(
                replay,
                List.of(new SegmentCache.SegmentRef(0, artifact, 0L, 1L)),
                GLOBAL,
                reader,
                cache,
                new ReplaySegmentReader(),
                PlaybackBufferOptions.builder().build(),
                DIRECT_EXECUTOR);

        Throwable failure = assertThrows(
                Exception.class,
                () -> buffer.framesBetween(Duration.ZERO, Duration.ofSeconds(1L))
                        .toCompletableFuture()
                        .join());

        assertNotEquals(null, failure);
        PlaybackBuffer.BufferProgress progress = buffer.progress(Duration.ZERO);
        assertEquals(0L, progress.memoryBytes());
        assertEquals(Duration.ZERO, progress.bufferedAhead());
        buffer.close();
        cache.close();
    }

    @Test
    void decodedBoundaryMismatchReportsExpectedAndActualIntervals(
            @TempDir Path temporaryDirectory) throws IOException {
        byte[] segmentBytes = writeSegment(temporaryDirectory, List.of(
                frame(10L, 1),
                frame(20L, 2)));
        ArtifactFile artifact = segmentArtifact(segmentBytes, 0);
        ReplayArtifactReader.VerifiedReplay replay = verifiedReplay(artifact);
        CountingStorage storage = new CountingStorage();
        storage.artifacts.put(artifact.path(), segmentBytes);
        ReplayArtifactReader reader = reader(storage, temporaryDirectory, DIRECT_EXECUTOR);
        DiskSegmentCache cache = new DiskSegmentCache(
                temporaryDirectory.resolve("cache"),
                1024L * 1024L,
                reader,
                DIRECT_EXECUTOR);
        PlaybackBuffer buffer = new PlaybackBuffer(
                replay,
                List.of(new SegmentCache.SegmentRef(0, artifact, 10L, 30L)),
                GLOBAL,
                reader,
                cache,
                new ReplaySegmentReader(),
                PlaybackBufferOptions.builder().build(),
                DIRECT_EXECUTOR);

        Throwable failure = assertThrows(
                Exception.class,
                () -> buffer.framesBetween(Duration.ZERO, Duration.ofNanos(31L))
                        .toCompletableFuture()
                        .join());

        assertEquals(
                "segment 0 time bounds do not match segment reference: "
                        + "expected [10, 30] but decoded [10, 20]",
                deepestCause(failure).getMessage());
        buffer.close();
        cache.close();
    }

    private static RawPacketFrame frame(long elapsedNanos, int payloadValue) {
        return new RawPacketFrame(
                elapsedNanos,
                elapsedNanos,
                payloadValue,
                PacketPhase.PLAY,
                1,
                PacketPayload.copyOf(new byte[]{(byte) payloadValue}));
    }

    private static SegmentCache.SegmentRef segmentRef(
            int ordinal,
            long startNanos,
            long endNanos,
            int size) {
        byte[] bytes = new byte[size];
        ArtifactFile artifact = segmentArtifact(bytes, ordinal);
        return new SegmentCache.SegmentRef(ordinal, artifact, startNanos, endNanos);
    }

    private static ArtifactFile segmentArtifact(byte[] bytes, int ordinal) {
        return new ArtifactFile(
                ArtifactType.SEGMENT,
                "tracks/0/segments/" + String.format("%08d", ordinal) + ".segment",
                bytes.length,
                sha256(bytes));
    }

    private static ReplayArtifactReader.VerifiedReplay verifiedReplay(ArtifactFile artifact) {
        return verifiedReplay(List.of(artifact), Duration.ofSeconds(4L));
    }

    private static ReplayArtifactReader.VerifiedReplay verifiedReplay(
            List<ArtifactFile> artifacts,
            Duration duration) {
        ReplayManifest manifest = ReplayManifest.of(
                REPLAY_ID.toString(),
                "paper-26.2",
                0,
                "fingerprint",
                1,
                duration.toNanos(),
                BarrierTimeline.ofTimes(List.of(0L)),
                List.of(GLOBAL),
                withIndex(artifacts));
        return new ReplayArtifactReader.VerifiedReplay(REPLAY_ID, manifest);
    }

    private static ReplayArtifactReader reader(
            CountingStorage storage,
            Path temporaryDirectory,
            Executor executor) {
        return new ReplayArtifactReader(
                storage,
                new dev.voldechse.replayframework.format.manifest.ReplayManifestCodec(),
                new ArtifactIntegrityVerifier(),
                executor,
                temporaryDirectory.resolve("reader-work"));
    }

    private static byte[] writeSegment(Path temporaryDirectory, List<RawPacketFrame> frames)
            throws IOException {
        Path target = temporaryDirectory.resolve("source-" + UUID.randomUUID() + ".segment");
        try (ReplaySegmentWriter writer = new ReplaySegmentWriter(target, "paper-26.2", GLOBAL)) {
            for (RawPacketFrame frame : frames) {
                writer.append(frame);
            }
            writer.finish();
        }
        return Files.readAllBytes(target);
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException exception) {
            throw new AssertionError(exception);
        }
    }

    private static Throwable deepestCause(Throwable failure) {
        Throwable current = failure;
        while (current.getCause() != null) {
            current = current.getCause();
        }
        return current;
    }

    private static final class CountingStorage implements ReplayStorage {

        private final Map<String, byte[]> artifacts = new ConcurrentHashMap<>();
        private final AtomicInteger fetchCount = new AtomicInteger();
        private volatile CompletableFuture<Void> fetchGate;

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
                ReplayId replayId,
                ArtifactKey key,
                Optional<ByteRange> range,
                Path target) {
            fetchCount.incrementAndGet();
            byte[] bytes = artifacts.get(key.value());
            if (bytes == null || range.isPresent()) {
                return CompletableFuture.failedFuture(new NoSuchFileException(key.value()));
            }
            CompletableFuture<Void> gate = fetchGate;
            CompletionStage<Void> ready = gate == null
                    ? CompletableFuture.completedFuture(null)
                    : gate;
            return ready.thenApply(ignored -> {
                try {
                    Files.createDirectories(target.toAbsolutePath().normalize().getParent());
                    Files.write(target, bytes);
                    return target;
                } catch (IOException exception) {
                    throw new RuntimeException(exception);
                }
            });
        }

        @Override
        public CompletionStage<Boolean> exists(ReplayId replayId, ArtifactKey key) {
            return CompletableFuture.completedFuture(artifacts.containsKey(key.value()));
        }

        @Override
        public CompletionStage<Void> delete(ReplayId replayId) {
            return CompletableFuture.completedFuture(null);
        }
    }

    /** Writes down what a buffer reports, in order. */
    private static final class ReportingObserver implements PlaybackObserver {
        private final List<String> reports = new java.util.concurrent.CopyOnWriteArrayList<>();

        @Override
        public void segmentLoaded(SegmentLoad load) {
            reports.add("load " + load.ordinal() + (load.fetched() ? " fetched" : " cached"));
        }

        @Override
        public void segmentEvicted(int track, int ordinal) {
            reports.add("evict " + ordinal);
        }
    }
}
