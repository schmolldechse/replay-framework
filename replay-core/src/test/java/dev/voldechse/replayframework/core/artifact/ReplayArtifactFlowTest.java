package dev.voldechse.replayframework.core.artifact;

import dev.voldechse.replayframework.core.diagnostics.ReplayDiagnostics;
import dev.voldechse.replayframework.format.track.TrackId;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.format.CorruptReplayArtifactException;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.manifest.ReplayManifest.ArtifactFile;
import dev.voldechse.replayframework.format.manifest.ReplayManifest.ArtifactType;
import dev.voldechse.replayframework.format.manifest.ReplayManifestCodec;
import dev.voldechse.replayframework.format.track.GlobalTrack;
import dev.voldechse.replayframework.format.track.WorldTrack;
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
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReplayArtifactFlowTest {

    private static final ReplayId REPLAY_ID = ReplayId.parse("11111111-1111-1111-1111-111111111111");
    private static final Executor DIRECT_EXECUTOR = Runnable::run;

    @Test
    void publisherUploadsManifestLastAndPublishesOnlyAfterIt(@TempDir Path temporaryDirectory)
            throws IOException {
        Path index = write(temporaryDirectory, "index", "index-bytes");
        Path segment = write(temporaryDirectory, "segment", "segment-bytes");
        Path checkpoint = write(temporaryDirectory, "checkpoint", "checkpoint-bytes");
        RecordingStorage storage = new RecordingStorage();
        ReplayManifestCodec codec = new ReplayManifestCodec();
        ReplayArtifactPublisher publisher = new ReplayArtifactPublisher(
                storage,
                codec,
                new ArtifactIntegrityVerifier(),
                DIRECT_EXECUTOR,
                temporaryDirectory.resolve("publisher-work"));

        ReplayArtifactPublisher.PublishedReplay published = publisher.publish(new ReplayArtifactPublisher.PublishRequest(
                        REPLAY_ID,
                        "paper-26.2",
                        0,
                        "sha256:registry",
                        1,
                        12L, BarrierTimeline.ofTimes(List.of(0L)),
                        List.of(new ReplayArtifactPublisher.TrackFiles(

                                new GlobalTrack(new TrackId(0)), index, List.of(segment), Map.of(0, checkpoint))), List.of()))
                .toCompletableFuture()
                .join();

        assertEquals(
                List.of(
                        "stage",
                        "put:tracks/0/segments/00000000.segment",
                        "put:tracks/0/checkpoints/00000000.checkpoint",
                        "put:tracks/0/index.bin",
                        "put:manifest.json",
                        "publish"),
                storage.events);
        ReplayManifest manifest = published.manifest();
        assertTrue(storage.published);
        assertEquals(REPLAY_ID.toString(), manifest.replayId());
        assertEquals(sha256(storage.publishedArtifacts.get("manifest.json")), published.manifestSha256());
        assertEquals(List.of(segment, checkpoint, index), storage.putSources.subList(0, 3), "uploaded where the recording sealed them");
        assertEquals(
                List.of("tracks/0/checkpoints/00000000.checkpoint", "tracks/0/index.bin", "tracks/0/segments/00000000.segment"),
                manifest.files().stream().map(ArtifactFile::path).toList());
        assertArrayEquals(
                codec.encode(manifest),
                storage.publishedArtifacts.get("manifest.json"));
        assertNoWorkDirectories(temporaryDirectory.resolve("publisher-work"));
    }

    @Test
    void publisherNamesCheckpointsByOrdinalAndNeedsNoneForABarrierWithoutContent(@TempDir Path temporaryDirectory)
            throws IOException {
        Path index = write(temporaryDirectory, "index", "index-bytes");
        Path checkpoint = write(temporaryDirectory, "checkpoint", "checkpoint-bytes");
        RecordingStorage storage = new RecordingStorage();
        ReplayArtifactPublisher publisher = new ReplayArtifactPublisher(
                storage,
                new ReplayManifestCodec(),
                new ArtifactIntegrityVerifier(),
                DIRECT_EXECUTOR,
                temporaryDirectory.resolve("publisher-work"));

        publisher.publish(new ReplayArtifactPublisher.PublishRequest(
                        REPLAY_ID, "paper-26.2", 0, "sha256:registry", 1, 12L, BarrierTimeline.ofTimes(List.of(0L)),
                        List.of(
                                new ReplayArtifactPublisher.TrackFiles(
                                        new GlobalTrack(new TrackId(0)), index, List.of(), Map.of(3, checkpoint)),
                                new ReplayArtifactPublisher.TrackFiles(
                                        new WorldTrack(new TrackId(1), "world", new dev.voldechse.replayframework.format.track.WorldDimension("minecraft:overworld", -64, 384)), index, List.of(), Map.of())), List.of()))
                .toCompletableFuture()
                .join();

        assertEquals(
                List.of(
                        "stage",
                        "put:tracks/0/checkpoints/00000003.checkpoint",
                        "put:tracks/0/index.bin",
                        "put:tracks/1/index.bin",
                        "put:manifest.json",
                        "publish"),
                storage.events);
    }

    @Test
    void publisherKeepsAtMostFourUploadsInFlightAndStopsAfterAFailure(@TempDir Path temporaryDirectory)
            throws IOException {
        Path index = write(temporaryDirectory, "index", "index-bytes");
        List<Path> segments = new ArrayList<>();
        for (int ordinal = 0; ordinal < 10; ordinal++) {
            segments.add(write(temporaryDirectory, "segment-" + ordinal, "segment-bytes-" + ordinal));
        }
        DeferredStorage storage = new DeferredStorage();
        ReplayArtifactPublisher publisher = new ReplayArtifactPublisher(
                storage,
                new ReplayManifestCodec(),
                new ArtifactIntegrityVerifier(),
                DIRECT_EXECUTOR,
                temporaryDirectory.resolve("publisher-work"));

        CompletableFuture<ReplayArtifactPublisher.PublishedReplay> result = publisher.publish(
                        new ReplayArtifactPublisher.PublishRequest(
                                REPLAY_ID, "paper-26.2", 0, "sha256:registry", 1, 12L, BarrierTimeline.ofTimes(List.of(0L)),
                                List.of(new ReplayArtifactPublisher.TrackFiles(
                                        new GlobalTrack(new TrackId(0)), index, segments, Map.of())), List.of()))
                .toCompletableFuture();
        assertEquals(4, storage.pending.size(), "four uploads start at once");

        while (!storage.pending.isEmpty()) {
            storage.pending.removeFirst().complete(null);
        }

        assertTrue(result.isDone() && !result.isCompletedExceptionally());
        assertEquals(4, storage.maxInFlight);
        assertEquals(12, storage.puts, "ten segments, the index and the manifest");

        DeferredStorage failing = new DeferredStorage();
        CompletableFuture<ReplayArtifactPublisher.PublishedReplay> failed = new ReplayArtifactPublisher(
                        failing,
                        new ReplayManifestCodec(),
                        new ArtifactIntegrityVerifier(),
                        DIRECT_EXECUTOR,
                        temporaryDirectory.resolve("publisher-work-failing"))
                .publish(new ReplayArtifactPublisher.PublishRequest(
                        REPLAY_ID, "paper-26.2", 0, "sha256:registry", 1, 12L, BarrierTimeline.ofTimes(List.of(0L)),
                        List.of(new ReplayArtifactPublisher.TrackFiles(
                                new GlobalTrack(new TrackId(0)), index, segments, Map.of())), List.of()))
                .toCompletableFuture();
        failing.pending.removeFirst().completeExceptionally(new IOException("put failed"));
        while (!failing.pending.isEmpty()) {
            failing.pending.removeFirst().complete(null);
        }

        assertTrue(failed.isCompletedExceptionally());
        assertEquals(4, failing.puts, "no artifact is started after the failure");
        assertFalse(failing.published);
    }

    @Test
    void publisherDoesNotPublishAfterAnArtifactPutFails(@TempDir Path temporaryDirectory)
            throws IOException {
        Path index = write(temporaryDirectory, "index", "index-bytes");
        Path segment = write(temporaryDirectory, "segment", "segment-bytes");
        Path checkpoint = write(temporaryDirectory, "checkpoint", "checkpoint-bytes");
        RecordingStorage storage = new RecordingStorage();
        storage.failureKey = "tracks/0/segments/00000000.segment";
        ReplayArtifactPublisher publisher = new ReplayArtifactPublisher(
                storage,
                new ReplayManifestCodec(),
                new ArtifactIntegrityVerifier(),
                DIRECT_EXECUTOR,
                temporaryDirectory.resolve("publisher-work"));

        assertThrows(
                CompletionException.class,
                () -> publisher.publish(new ReplayArtifactPublisher.PublishRequest(
                                REPLAY_ID,
                                "paper-26.2",
                                0,
                                "sha256:registry",
                                1,
                                12L, BarrierTimeline.ofTimes(List.of(0L)),
                                List.of(new ReplayArtifactPublisher.TrackFiles(

                                        new GlobalTrack(new TrackId(0)), index, List.of(segment), Map.of(0, checkpoint))), List.of()))
                        .toCompletableFuture()
                        .join());

        assertFalse(storage.events.contains("publish"));
        assertFalse(storage.published);
        assertNoWorkDirectories(temporaryDirectory.resolve("publisher-work"));
    }

    @Test
    void publisherRemovesStaleWorkDirectoriesOnConstruction(@TempDir Path temporaryDirectory)
            throws IOException {
        Path work = temporaryDirectory.resolve("publisher-work");
        Path stale = Files.createDirectories(work.resolve(".publish-old"));
        Path fresh = Files.createDirectories(work.resolve(".publish-new"));
        Instant now = Instant.parse("2026-08-25T10:00:00Z");
        Files.setLastModifiedTime(stale, FileTime.from(now.minus(Duration.ofHours(2))));
        Files.setLastModifiedTime(fresh, FileTime.from(now));

        new ReplayArtifactPublisher(
                new RecordingStorage(),
                new ReplayManifestCodec(),
                new ArtifactIntegrityVerifier(),
                DIRECT_EXECUTOR,
                work,
                new ReplayDiagnostics(),
                Clock.fixed(now, ZoneOffset.UTC));

        assertFalse(Files.exists(stale));
        assertTrue(Files.exists(fresh));
    }

    @Test
    void readerRejectsHashMismatchWithoutReplacingExistingTarget(@TempDir Path temporaryDirectory)
            throws IOException {
        ReplayManifestCodec codec = new ReplayManifestCodec();
        byte[] expectedBytes = "expected-index".getBytes();
        ReplayManifest manifest = manifestWithIndex(expectedBytes);
        RecordingStorage storage = new RecordingStorage();
        storage.publishedArtifacts.put("manifest.json", codec.encode(manifest));
        storage.publishedArtifacts.put("tracks/0/index.bin", "corrupted-index".getBytes());
        ReplayArtifactReader reader = new ReplayArtifactReader(
                storage,
                codec,
                new ArtifactIntegrityVerifier(),
                DIRECT_EXECUTOR,
                temporaryDirectory.resolve("reader-work"));
        ReplayArtifactReader.VerifiedReplay replay = reader.openVerified(REPLAY_ID, sha256(storage.publishedArtifacts.get("manifest.json")))
                .toCompletableFuture()
                .join();
        Path target = write(temporaryDirectory, "target.bin", "keep-existing-target");

        CompletionException failure = assertThrows(
                CompletionException.class,
                () -> reader.fetchVerified(replay, manifest.files().getFirst(), target)
                        .toCompletableFuture()
                        .join());

        assertTrue(failure.getCause() instanceof CorruptReplayArtifactException);
        assertEquals("keep-existing-target", Files.readString(target));
    }

    @Test
    void readerFetchesIntoAWorkFileBesideItsDownloads(@TempDir Path temporaryDirectory)
            throws IOException {
        ReplayManifestCodec codec = new ReplayManifestCodec();
        byte[] indexBytes = "expected-index".getBytes();
        ReplayManifest manifest = manifestWithIndex(indexBytes);
        RecordingStorage storage = new RecordingStorage();
        storage.publishedArtifacts.put("manifest.json", codec.encode(manifest));
        storage.publishedArtifacts.put("tracks/0/index.bin", indexBytes);
        Path workDirectory = temporaryDirectory.resolve("reader-work");
        ReplayArtifactReader reader = new ReplayArtifactReader(
                storage,
                codec,
                new ArtifactIntegrityVerifier(),
                DIRECT_EXECUTOR,
                workDirectory);
        ReplayArtifactReader.VerifiedReplay replay = reader.openVerified(REPLAY_ID, sha256(storage.publishedArtifacts.get("manifest.json")))
                .toCompletableFuture()
                .join();

        // The target must share the download's directory, or the atomic move
        // fails where the system temp is another filesystem (WSL /tmp vs /mnt/c).
        Path target = reader.createWorkFile("replay-index-", ".bin");
        Path fetched = reader.fetchVerified(replay, manifest.files().getFirst(), target)
                .toCompletableFuture()
                .join();

        assertEquals(workDirectory.toAbsolutePath().normalize(), fetched.getParent());
        assertArrayEquals(indexBytes, Files.readAllBytes(fetched));
    }

    @Test
    void readerRejectsAManifestThatDiffersFromTheCatalogDigest(@TempDir Path temporaryDirectory) {
        ReplayManifestCodec codec = new ReplayManifestCodec();
        ReplayManifest manifest = manifestWithIndex("expected-index".getBytes());
        RecordingStorage storage = new RecordingStorage();
        byte[] stored = codec.encode(manifest);
        storage.publishedArtifacts.put("manifest.json", stored);
        ReplayArtifactReader reader = new ReplayArtifactReader(
                storage, codec, new ArtifactIntegrityVerifier(), DIRECT_EXECUTOR,
                temporaryDirectory.resolve("reader-work"));

        CompletionException failure = assertThrows(
                CompletionException.class,
                () -> reader.openVerified(REPLAY_ID, sha256("another manifest".getBytes()))
                        .toCompletableFuture()
                        .join());

        assertTrue(failure.getCause() instanceof CorruptReplayArtifactException);
        assertEquals(manifest, reader.openVerified(REPLAY_ID, sha256(stored)).toCompletableFuture().join().manifest());
    }

    @Test
    void readerReportsMissingManifestAsUnavailable(@TempDir Path temporaryDirectory) {
        RecordingStorage storage = new RecordingStorage();
        ReplayArtifactReader reader = new ReplayArtifactReader(
                storage,
                new ReplayManifestCodec(),
                new ArtifactIntegrityVerifier(),
                DIRECT_EXECUTOR,
                temporaryDirectory.resolve("reader-work"));

        CompletionException failure = assertThrows(
                CompletionException.class,
                () -> reader.openVerified(REPLAY_ID, "0".repeat(64)).toCompletableFuture().join());

        assertTrue(failure.getCause() instanceof dev.voldechse.replayframework.format.CorruptReplayArtifactException);
    }

    private static ReplayManifest manifestWithIndex(byte[] bytes) {
        return ReplayManifest.of(
                REPLAY_ID.toString(),
                "paper-26.2",
                0,
                "sha256:registry",
                1,
                0L,
                BarrierTimeline.ofTimes(List.of(0L)),
                List.of(new GlobalTrack(new TrackId(0))),
                List.of(new ArtifactFile(ArtifactType.INDEX, "tracks/0/index.bin", bytes.length, sha256(bytes))));
    }

    private static void assertNoWorkDirectories(Path root) throws IOException {
        if (!Files.isDirectory(root)) {
            return;
        }
        try (var paths = Files.list(root)) {
            assertEquals(List.of(), paths.filter(Files::isDirectory).toList());
        }
    }

    private static Path write(Path directory, String name, String content) throws IOException {
        Path path = directory.resolve(name);
        Files.writeString(path, content);
        return path;
    }

    private static String sha256(byte[] bytes) {
        try {
            return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException exception) {
            throw new AssertionError(exception);
        }
    }

    private static final class RecordingStorage implements ReplayStorage {

        private final List<String> events = new ArrayList<>();
        private final List<Path> putSources = new ArrayList<>();
        private final Map<String, byte[]> stagedArtifacts = new HashMap<>();
        private final Map<String, byte[]> publishedArtifacts = new HashMap<>();
        private String failureKey;
        private boolean published;

        @Override
        public CompletionStage<StagingReplay> stage(ReplayId replayId) {
            events.add("stage");
            return CompletableFuture.completedFuture(new RecordingStaging(replayId));
        }

        @Override
        public CompletionStage<Void> put(StagingReplay staging, ArtifactKey key, Path source) {
            events.add("put:" + key.value());
            putSources.add(source);
            if (key.value().equals(failureKey)) {
                return CompletableFuture.failedFuture(new IOException("configured put failure"));
            }
            try {
                stagedArtifacts.put(key.value(), Files.readAllBytes(source));
                return CompletableFuture.completedFuture(null);
            } catch (IOException exception) {
                return CompletableFuture.failedFuture(exception);
            }
        }

        @Override
        public CompletionStage<Void> publish(StagingReplay staging) {
            events.add("publish");
            if (!stagedArtifacts.containsKey("manifest.json")) {
                return CompletableFuture.failedFuture(new IOException("manifest marker missing"));
            }
            publishedArtifacts.clear();
            publishedArtifacts.putAll(stagedArtifacts);
            published = true;
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public CompletionStage<Path> fetch(
                ReplayId replayId,
                ArtifactKey key,
                Optional<ByteRange> range,
                Path target) {
            byte[] bytes = publishedArtifacts.get(key.value());
            if (bytes == null || range.isPresent()) {
                return CompletableFuture.failedFuture(new NoSuchFileException(key.value()));
            }
            try {
                Files.createDirectories(target.toAbsolutePath().normalize().getParent());
                Files.write(target, bytes);
                return CompletableFuture.completedFuture(target);
            } catch (IOException exception) {
                return CompletableFuture.failedFuture(exception);
            }
        }

        @Override
        public CompletionStage<Boolean> exists(ReplayId replayId, ArtifactKey key) {
            return CompletableFuture.completedFuture(publishedArtifacts.containsKey(key.value()));
        }

        @Override
        public CompletionStage<Void> delete(ReplayId replayId) {
            publishedArtifacts.clear();
            stagedArtifacts.clear();
            return CompletableFuture.completedFuture(null);
        }
    }

    /** A storage whose uploads finish when the test says so. */
    private static final class DeferredStorage implements ReplayStorage {

        private final java.util.ArrayDeque<CompletableFuture<Void>> pending = new java.util.ArrayDeque<>();
        private int inFlight;
        private int maxInFlight;
        private int puts;
        private boolean published;

        @Override
        public CompletionStage<StagingReplay> stage(ReplayId replayId) {
            return CompletableFuture.completedFuture(new RecordingStaging(replayId));
        }

        @Override
        public CompletionStage<Void> put(StagingReplay staging, ArtifactKey key, Path source) {
            puts++;
            inFlight++;
            maxInFlight = Math.max(maxInFlight, inFlight);
            CompletableFuture<Void> upload = new CompletableFuture<>();
            pending.add(upload);
            return upload.whenComplete((ignored, failure) -> inFlight--);
        }

        @Override
        public CompletionStage<Void> publish(StagingReplay staging) {
            published = true;
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public CompletionStage<Path> fetch(ReplayId replayId, ArtifactKey key, Optional<ByteRange> range, Path target) {
            return CompletableFuture.failedFuture(new NoSuchFileException(key.value()));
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

    private record RecordingStaging(ReplayId replayId) implements StagingReplay {
    }
}
