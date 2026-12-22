package dev.voldechse.replayframework.storage;

import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.storage.identity.StoreId;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Backend-neutral contract of the replay storage boundary.
 */
public abstract class ReplayStorageContract {

    /** An S3 backend reports what the service refused with the SDK's own unchecked exception. */
    private static final Class<Exception> STORAGE_FAILURE = Exception.class;
    private static final ReplayId REPLAY_ID =
            ReplayId.parse("11111111-1111-1111-1111-111111111111");

    @TempDir
    protected Path root;

    private ReplayStorage storage;
    private Path cacheRoot;

    /** Creates the backend under test using the supplied temporary root. */
    protected abstract ReplayStorage createStorage(Path root);

    /** Opens the store of {@link #createStorage} once more, as another server would. */
    protected abstract ReplayStorage reopenStorage();

    @BeforeEach
    void setUp() throws IOException {
        storage = createStorage(root);
        cacheRoot = Files.createTempDirectory(root.getParent(), "replay-storage-cache-");
    }

    @AfterEach
    void tearDown() throws IOException {
        if (storage != null) {
            storage.delete(REPLAY_ID);
        }
        if (cacheRoot != null) {
            deleteTree(cacheRoot);
        }
    }

    @Test
    void carriesNoIdentityBeforeItIsEstablished() throws IOException {
        assertEquals(Optional.empty(), storage.identity());
        assertFalse(Files.exists(root.resolve("store.json")));
    }

    @Test
    void keepsItsIdentityForEveryServerAndEveryReplay() throws IOException {
        StoreId established = storage.establishIdentity();

        assertEquals(Optional.of(established), storage.identity());
        assertEquals(established, storage.establishIdentity());

        StagingReplay staging = stage();
        put(staging, "manifest.json", new byte[] {'{', '}'});
        storage.publish(staging);
        storage.delete(REPLAY_ID);

        ReplayStorage reopened = reopenStorage();
        assertEquals(Optional.of(established), reopened.identity());
        assertEquals(established, reopened.establishIdentity());
    }

    @Test
    void givesServersThatStartTogetherOneIdentity() throws Exception {
        ReplayStorage other = reopenStorage();
        List<Callable<StoreId>> servers = List.of(
                storage::establishIdentity, other::establishIdentity,
                storage::establishIdentity, other::establishIdentity);
        Set<StoreId> identities = new HashSet<>();
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (Future<StoreId> identity : executor.invokeAll(servers)) {
                identities.add(identity.get());
            }
        }
        assertEquals(Set.of(storage.identity().orElseThrow()), identities);
    }

    @Test
    void doesNotExposeStagedArtifactsBeforePublish() throws IOException {
        StagingReplay staging = stage();
        put(staging, "segments/00000000.segment", new byte[] {1, 2, 3});

        assertFalse(storage.exists(REPLAY_ID, ArtifactKey.of("segments/00000000.segment")));
        assertThrows(STORAGE_FAILURE, () -> storage.fetch(
                REPLAY_ID,
                ArtifactKey.of("segments/00000000.segment"),
                Optional.empty(),
                cacheRoot.resolve("before-publish.segment")));
    }

    @Test
    void publishesAndReadsCompleteArtifacts() throws IOException {
        StagingReplay staging = stage();
        byte[] segmentBytes = {0, 1, 2, 3, 4, 5, 6, 7};
        put(staging, "segments/00000000.segment", segmentBytes);
        put(staging, "index.bin", new byte[] {8, 9});
        put(staging, "manifest.json", new byte[] {'{', '}'});

        storage.publish(staging);

        Path target = cacheRoot.resolve("full.segment");
        Path result = storage.fetch(
                REPLAY_ID,
                ArtifactKey.of("segments/00000000.segment"),
                Optional.empty(),
                target);

        assertEquals(target.toAbsolutePath().normalize(), result);
        assertTrue(storage.exists(REPLAY_ID, ArtifactKey.of("manifest.json")));
        assertArrayEquals(segmentBytes, Files.readAllBytes(result));
    }

    @Test
    void requiresManifestBeforePublishAndKeepsStagingOpen() throws IOException {
        StagingReplay staging = stage();

        assertThrows(STORAGE_FAILURE,
                () -> storage.publish(staging));
        assertFalse(storage.exists(REPLAY_ID, ArtifactKey.of("manifest.json")));

        put(staging, "manifest.json", new byte[] {'{', '}'});
        storage.publish(staging);
        assertTrue(storage.exists(REPLAY_ID, ArtifactKey.of("manifest.json")));
    }

    @Test
    void readsExactByteRangeAndPreservesTargetOnRangeFailure() throws IOException {
        StagingReplay staging = stage();
        byte[] segmentBytes = {0, 1, 2, 3, 4, 5, 6, 7};
        put(staging, "segments/00000000.segment", segmentBytes);
        put(staging, "manifest.json", new byte[] {'{', '}'});
        storage.publish(staging);

        Path rangeTarget = cacheRoot.resolve("range.segment");
        Path result = storage.fetch(
                REPLAY_ID,
                ArtifactKey.of("segments/00000000.segment"),
                Optional.of(new ByteRange(2, 6)),
                rangeTarget);
        assertEquals(rangeTarget.toAbsolutePath().normalize(), result);
        assertArrayEquals(new byte[] {2, 3, 4, 5}, Files.readAllBytes(result));

        Path failureTarget = cacheRoot.resolve("failure.segment");
        Files.write(failureTarget, new byte[] {99});
        assertThrows(STORAGE_FAILURE, () -> storage.fetch(
                REPLAY_ID,
                ArtifactKey.of("segments/00000000.segment"),
                Optional.of(new ByteRange(7, 9)),
                failureTarget));
        assertArrayEquals(new byte[] {99}, Files.readAllBytes(failureTarget));
    }

    @Test
    void refusesFetchTargetInsideStorageRoot() throws IOException {
        StagingReplay staging = stage();
        put(staging, "manifest.json", new byte[] {'{', '}'});
        storage.publish(staging);

        Path forbiddenTarget = root.resolve("forbidden-cache.bin");
        assertThrows(STORAGE_FAILURE, () -> storage.fetch(
                REPLAY_ID,
                ArtifactKey.of("manifest.json"),
                Optional.empty(),
                forbiddenTarget));
        assertFalse(Files.exists(forbiddenTarget));
    }

    @Test
    void rejectsDuplicatePutAndKeepsOriginalBytes() throws IOException {
        StagingReplay staging = stage();
        put(staging, "manifest.json", new byte[] {'o', 'l', 'd'});
        Path replacement = Files.write(root.resolve("replacement.manifest"),
                new byte[] {'n', 'e', 'w'});

        assertThrows(STORAGE_FAILURE, () -> storage.put(
                staging,
                ArtifactKey.of("manifest.json"),
                replacement));

        storage.publish(staging);
        Path target = cacheRoot.resolve("manifest.json");
        storage.fetch(REPLAY_ID, ArtifactKey.of("manifest.json"), Optional.empty(), target);
        assertArrayEquals(new byte[] {'o', 'l', 'd'}, Files.readAllBytes(target));
    }

    @Test
    void takesSeveralArtifactsOfOneReplayAtOnce() throws Exception {
        StagingReplay staging = stage();
        List<Callable<Void>> puts = new ArrayList<>();
        for (int index = 0; index < 8; index++) {
            byte content = (byte) index;
            puts.add(() -> {
                put(staging, "segments/0000000" + content + ".segment", new byte[] {content});
                return null;
            });
        }
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (Future<Void> put : executor.invokeAll(puts)) {
                put.get();
            }
        }
        put(staging, "manifest.json", new byte[] {'{', '}'});
        storage.publish(staging);

        for (int index = 0; index < 8; index++) {
            ArtifactKey key = ArtifactKey.of("segments/0000000" + index + ".segment");
            Path target = storage.fetch(REPLAY_ID, key, Optional.empty(), cacheRoot.resolve(index + ".segment"));
            assertArrayEquals(new byte[] {(byte) index}, Files.readAllBytes(target));
        }
    }

    @Test
    void deletesPublishedAndStagedDataIdempotently() throws IOException {
        StagingReplay staging = stage();
        put(staging, "manifest.json", new byte[] {'{', '}'});
        storage.publish(staging);

        storage.delete(REPLAY_ID);
        assertFalse(storage.exists(REPLAY_ID, ArtifactKey.of("manifest.json")));
        storage.delete(REPLAY_ID);
        assertTrue(Files.exists(root));
    }

    @Test
    void rejectsTraversalKeysBeforeStorageOperations() {
        assertThrows(IllegalArgumentException.class, () -> ArtifactKey.of("../outside"));
        assertThrows(IllegalArgumentException.class, () -> ArtifactKey.of("/outside"));
        assertThrows(IllegalArgumentException.class,
                () -> ArtifactKey.of("segments/../outside"));
        assertThrows(IllegalArgumentException.class,
                () -> ArtifactKey.of("segments//outside"));
        assertThrows(IllegalArgumentException.class,
                () -> ArtifactKey.of("segments\\..\\outside"));
        assertThrows(IllegalArgumentException.class, () -> new ByteRange(-1, 1));
        assertThrows(IllegalArgumentException.class, () -> new ByteRange(1, 1));
    }

    private StagingReplay stage() throws IOException {
        return storage.stage(REPLAY_ID);
    }

    private void put(StagingReplay staging, String key, byte[] bytes) throws IOException {
        Path source = Files.createTempFile(root.getParent(), "replay-storage-source-", ".bin");
        Files.write(source, bytes);
        storage.put(staging, ArtifactKey.of(key), source);
        Files.deleteIfExists(source);
    }

    private static void deleteTree(Path path) throws IOException {
        if (!Files.exists(path)) {
            return;
        }
        try (var paths = Files.walk(path)) {
            paths.sorted((left, right) -> right.getNameCount() - left.getNameCount())
                    .forEach(current -> {
                        try {
                            Files.deleteIfExists(current);
                        } catch (IOException exception) {
                            throw new ContractCleanupException(exception);
                        }
                    });
        } catch (ContractCleanupException exception) {
            throw exception.ioException;
        }
    }

    private static final class ContractCleanupException extends RuntimeException {
        private final IOException ioException;

        private ContractCleanupException(IOException ioException) {
            this.ioException = ioException;
        }
    }
}
