package dev.voldechse.replayframework.core.artifact;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.replay.StubReplayPackets;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.replay.IncompatibleReplayException;
import dev.voldechse.replayframework.api.replay.ReplayCompatibility;
import dev.voldechse.replayframework.core.diagnostics.ReplayDiagnostics;
import dev.voldechse.replayframework.core.port.ReplayCatalogStub;
import dev.voldechse.replayframework.core.port.ReplayRepository;
import dev.voldechse.replayframework.format.CorruptReplayArtifactException;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.manifest.ReplayManifest.ArtifactFile;
import dev.voldechse.replayframework.format.manifest.ReplayManifest.ArtifactType;
import dev.voldechse.replayframework.format.manifest.ReplayManifestCodec;
import dev.voldechse.replayframework.format.track.TrackId;
import dev.voldechse.replayframework.format.track.type.GlobalTrack;
import dev.voldechse.replayframework.format.track.type.WorldDimension;
import dev.voldechse.replayframework.format.track.type.WorldTrack;
import dev.voldechse.replayframework.storage.ArtifactKey;
import dev.voldechse.replayframework.storage.ByteRange;
import dev.voldechse.replayframework.storage.StagingReplay;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReplayArtifactFlowTest {

    private static final ReplayId REPLAY_ID = ReplayId.parse("11111111-1111-1111-1111-111111111111");

    @Test
    void publisherUploadsManifestLastAndPublishesOnlyAfterIt(@TempDir Path temporaryDirectory)
            throws IOException {
        Path index = write(temporaryDirectory, "index", "index-bytes");
        Path segment = write(temporaryDirectory, "segment", "segment-bytes");
        Path checkpoint = write(temporaryDirectory, "checkpoint", "checkpoint-bytes");
        RecordingStorage storage = new RecordingStorage();
        ReplayManifestCodec codec = new ReplayManifestCodec();
        ReplayArtifactPublisher publisher = new ReplayArtifactPublisher(
                codec,
                new ArtifactIntegrityVerifier(),
                temporaryDirectory.resolve("publisher-work"));

        ReplayArtifactPublisher.PublishedReplay published = publisher.publish(storage, new ReplayArtifactPublisher.PublishRequest(
                        REPLAY_ID,
                        "paper-26.2",
                        0,
                        StubReplayPackets.NO_NUMBERS,
                        1,
                        12L, BarrierTimeline.ofTimes(List.of(0L)),
                        List.of(new ReplayArtifactPublisher.TrackFiles(

                                new GlobalTrack(new TrackId(0)), index, List.of(segment), Map.of(0, checkpoint))), List.of()));

        assertUploaded(
                List.of(
                        "put:tracks/0/checkpoints/00000000.checkpoint",
                        "put:tracks/0/index.bin",
                        "put:tracks/0/segments/00000000.segment"),
                storage);
        ReplayManifest manifest = published.manifest();
        assertTrue(storage.published);
        assertEquals(REPLAY_ID.toString(), manifest.replayId());
        assertEquals(sha256(storage.publishedArtifacts.get("manifest.json")), published.manifestSha256());
        assertEquals(Set.of(segment, checkpoint, index), Set.copyOf(storage.putSources.subList(0, 3)),
                "uploaded where the recording sealed them");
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
                new ReplayManifestCodec(),
                new ArtifactIntegrityVerifier(),
                temporaryDirectory.resolve("publisher-work"));

        publisher.publish(storage, new ReplayArtifactPublisher.PublishRequest(
                        REPLAY_ID, "paper-26.2", 0, StubReplayPackets.NO_NUMBERS, 1, 12L, BarrierTimeline.ofTimes(List.of(0L)),
                        List.of(
                                new ReplayArtifactPublisher.TrackFiles(
                                        new GlobalTrack(new TrackId(0)), index, List.of(), Map.of(3, checkpoint)),
                                new ReplayArtifactPublisher.TrackFiles(
                                        new WorldTrack(new TrackId(1), "world", new WorldDimension("minecraft:overworld", -64, 384)), index, List.of(), Map.of())), List.of()));

        assertUploaded(
                List.of(
                        "put:tracks/0/checkpoints/00000003.checkpoint",
                        "put:tracks/0/index.bin",
                        "put:tracks/1/index.bin"),
                storage);
    }

    @Test
    void publisherUploadsFourArtifactsAtOnceAndTheManifestAlone(@TempDir Path temporaryDirectory)
            throws IOException {
        Path index = write(temporaryDirectory, "index", "index-bytes");
        List<Path> segments = new ArrayList<>();
        for (int ordinal = 0; ordinal < 11; ordinal++) {
            segments.add(write(temporaryDirectory, "segment-" + ordinal, "segment-bytes-" + ordinal));
        }
        // An artifact is stored only once four of them are on their way.
        CyclicBarrier four = new CyclicBarrier(4);
        RecordingStorage storage = new RecordingStorage() {
            @Override
            public void put(StagingReplay staging, ArtifactKey key, Path source) throws IOException {
                if (!key.value().equals("manifest.json")) {
                    try {
                        four.await(10L, TimeUnit.SECONDS);
                    } catch (Exception exception) {
                        throw new IOException(exception);
                    }
                }
                super.put(staging, key, source);
            }
        };

        new ReplayArtifactPublisher(
                new ReplayManifestCodec(),
                new ArtifactIntegrityVerifier(),
                temporaryDirectory.resolve("publisher-work"))
                .publish(storage, new ReplayArtifactPublisher.PublishRequest(
                        REPLAY_ID, "paper-26.2", 0, StubReplayPackets.NO_NUMBERS, 1, 12L, BarrierTimeline.ofTimes(List.of(0L)),
                        List.of(new ReplayArtifactPublisher.TrackFiles(
                                new GlobalTrack(new TrackId(0)), index, segments, Map.of())), List.of()));

        assertEquals(13, storage.publishedArtifacts.size(), "eleven segments, the index and the manifest");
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
                new ReplayManifestCodec(),
                new ArtifactIntegrityVerifier(),
                temporaryDirectory.resolve("publisher-work"));

        assertThrows(
                IOException.class,
                () -> publisher.publish(storage, new ReplayArtifactPublisher.PublishRequest(
                                REPLAY_ID,
                                "paper-26.2",
                                0,
                                StubReplayPackets.NO_NUMBERS,
                                1,
                                12L, BarrierTimeline.ofTimes(List.of(0L)),
                                List.of(new ReplayArtifactPublisher.TrackFiles(

                                        new GlobalTrack(new TrackId(0)), index, List.of(segment), Map.of(0, checkpoint))), List.of())));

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
                new ReplayManifestCodec(),
                new ArtifactIntegrityVerifier(),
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
                FakeStorage.only(storage),
                catalog(storage, manifest),
                codec,
                new ArtifactIntegrityVerifier(),
                temporaryDirectory.resolve("reader-work"));
        ReplayArtifactReader.VerifiedReplay replay = reader.openVerified(REPLAY_ID);
        Path target = write(temporaryDirectory, "target.bin", "keep-existing-target");

        assertThrows(
                CorruptReplayArtifactException.class,
                () -> reader.fetchVerified(replay, manifest.files().getFirst(), target));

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
                FakeStorage.only(storage),
                catalog(storage, manifest),
                codec,
                new ArtifactIntegrityVerifier(),
                workDirectory);
        ReplayArtifactReader.VerifiedReplay replay = reader.openVerified(REPLAY_ID);

        // The target must share the download's directory, or the atomic move
        // fails where the system temp is another filesystem (WSL /tmp vs /mnt/c).
        Path target = reader.createWorkFile("replay-index-", ".bin");
        Path fetched = reader.fetchVerified(replay, manifest.files().getFirst(), target);

        assertEquals(workDirectory.toAbsolutePath().normalize(), fetched.getParent());
        assertArrayEquals(indexBytes, Files.readAllBytes(fetched));
    }

    @Test
    void readerRejectsAManifestThatDiffersFromTheCatalogDigest(@TempDir Path temporaryDirectory) throws IOException {
        ReplayManifestCodec codec = new ReplayManifestCodec();
        ReplayManifest manifest = manifestWithIndex("expected-index".getBytes());
        RecordingStorage storage = new RecordingStorage();
        storage.publishedArtifacts.put("manifest.json", codec.encode(manifest));

        assertThrows(
                CorruptReplayArtifactException.class,
                () -> reader(temporaryDirectory, storage, ReplayCatalogStub.available(
                        manifest, sha256("another manifest".getBytes()), storage.id())).openVerified(REPLAY_ID));

        assertEquals(manifest, reader(temporaryDirectory, storage, catalog(storage, manifest))
                .openVerified(REPLAY_ID).manifest());
    }

    @Test
    void readerReportsMissingManifestAsUnavailable(@TempDir Path temporaryDirectory) {
        RecordingStorage storage = new RecordingStorage();
        ReplayManifest manifest = manifestWithIndex("expected-index".getBytes());

        assertThrows(
                CorruptReplayArtifactException.class,
                () -> reader(temporaryDirectory, storage, catalog(storage, manifest)).openVerified(REPLAY_ID));
    }

    @Test
    void readerOpensAReplayInTheStoreTheCatalogNamesAndNotInTheActiveOne(@TempDir Path temporaryDirectory)
            throws IOException {
        byte[] index = "expected-index".getBytes();
        ReplayManifest manifest = manifestWithIndex(index);
        RecordingStorage old = new RecordingStorage();
        old.publishedArtifacts.put("manifest.json", new ReplayManifestCodec().encode(manifest));
        old.publishedArtifacts.put("tracks/0/index.bin", index);
        RecordingStorage active = new RecordingStorage();
        ReplayArtifactReader reader = new ReplayArtifactReader(
                new ReplayStores(Map.of("old", old, "active", active), "active"),
                catalog(old, manifest),
                new ReplayManifestCodec(),
                new ArtifactIntegrityVerifier(),
                temporaryDirectory.resolve("reader-work"));

        ReplayArtifactReader.VerifiedReplay replay = reader.openVerified(REPLAY_ID);
        Path target = temporaryDirectory.resolve("index.bin");
        reader.fetchVerified(replay, manifest.files().getFirst(), target);

        assertArrayEquals(index, Files.readAllBytes(target));
    }

    @Test
    void readerSaysThatAStoreIsMissingInsteadOfCallingTheReplayCorrupt(@TempDir Path temporaryDirectory) {
        ReplayManifest manifest = manifestWithIndex("expected-index".getBytes());
        RecordingStorage elsewhere = new RecordingStorage();

        IncompatibleReplayException failure = assertThrows(IncompatibleReplayException.class,
                () -> reader(temporaryDirectory, new RecordingStorage(), catalog(elsewhere, manifest))
                        .openVerified(REPLAY_ID));

        assertEquals(new ReplayCompatibility.StoreMissing(elsewhere.id().toString()), failure.compatibility());
    }

    private static ReplayArtifactReader reader(
            Path directory, RecordingStorage storage, ReplayRepository catalog) {
        return new ReplayArtifactReader(
                FakeStorage.only(storage),
                catalog,
                new ReplayManifestCodec(),
                new ArtifactIntegrityVerifier(),
                directory.resolve("reader-work"));
    }

    private static ReplayRepository catalog(RecordingStorage storage, ReplayManifest manifest) {
        return ReplayCatalogStub.available(
                manifest, sha256(new ReplayManifestCodec().encode(manifest)), storage.id());
    }

    private static ReplayManifest manifestWithIndex(byte[] bytes) {
        return ReplayManifest.of(
                REPLAY_ID.toString(),
                "paper-26.2",
                0,
                StubReplayPackets.NO_NUMBERS,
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

    /** The artifacts in any order, for several are uploaded at once, but the manifest after all of them. */
    private static void assertUploaded(List<String> artifacts, RecordingStorage storage) {
        List<String> events = storage.events;
        assertEquals("stage", events.getFirst());
        assertEquals(artifacts, events.subList(1, events.size() - 2).stream().sorted().toList());
        assertEquals(List.of("put:manifest.json", "publish"), events.subList(events.size() - 2, events.size()));
    }

    private static class RecordingStorage extends FakeStorage {

        private final List<String> events = Collections.synchronizedList(new ArrayList<>());
        private final List<Path> putSources = Collections.synchronizedList(new ArrayList<>());
        private final Map<String, byte[]> stagedArtifacts = new ConcurrentHashMap<>();
        private final Map<String, byte[]> publishedArtifacts = new ConcurrentHashMap<>();
        private String failureKey;
        private boolean published;

        @Override
        public StagingReplay stage(ReplayId replayId) {
            events.add("stage");
            return new RecordingStaging(replayId);
        }

        @Override
        public void put(StagingReplay staging, ArtifactKey key, Path source) throws IOException {
            events.add("put:" + key.value());
            putSources.add(source);
            if (key.value().equals(failureKey)) {
                throw new IOException("configured put failure");
            }
            stagedArtifacts.put(key.value(), Files.readAllBytes(source));
        }

        @Override
        public void publish(StagingReplay staging) throws IOException {
            events.add("publish");
            if (!stagedArtifacts.containsKey("manifest.json")) {
                throw new IOException("manifest marker missing");
            }
            publishedArtifacts.clear();
            publishedArtifacts.putAll(stagedArtifacts);
            published = true;
        }

        @Override
        public Path fetch(
                ReplayId replayId,
                ArtifactKey key,
                Optional<ByteRange> range,
                Path target) throws IOException {
            byte[] bytes = publishedArtifacts.get(key.value());
            if (bytes == null || range.isPresent()) {
                throw new NoSuchFileException(key.value());
            }
            Files.createDirectories(target.toAbsolutePath().normalize().getParent());
            return Files.write(target, bytes);
        }

        @Override
        public boolean exists(ReplayId replayId, ArtifactKey key) {
            return publishedArtifacts.containsKey(key.value());
        }

        @Override
        public void delete(ReplayId replayId) {
            publishedArtifacts.clear();
            stagedArtifacts.clear();
        }
    }

    private record RecordingStaging(ReplayId replayId) implements StagingReplay {
    }
}
