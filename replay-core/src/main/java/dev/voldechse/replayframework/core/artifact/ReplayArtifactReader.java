package dev.voldechse.replayframework.core.artifact;

import dev.voldechse.replayframework.api.failure.ReplayException;
import dev.voldechse.replayframework.api.failure.ReplayStorageException;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.api.replay.ReplayNotFoundException;
import dev.voldechse.replayframework.api.replay.ReplayStateException;
import dev.voldechse.replayframework.core.diagnostics.ReplayDiagnostics;
import dev.voldechse.replayframework.core.port.ReplayRepository;
import dev.voldechse.replayframework.format.CorruptReplayArtifactException;
import dev.voldechse.replayframework.format.UnsupportedReplayFormatException;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.manifest.ReplayManifest.ArtifactFile;
import dev.voldechse.replayframework.format.manifest.ReplayManifestCodec;
import dev.voldechse.replayframework.storage.ArtifactKey;
import dev.voldechse.replayframework.storage.ReplayStorage;
import dev.voldechse.replayframework.storage.identity.StoreId;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * Reads only committed replay artifacts and verifies every downloaded member before exposing it.
 *
 * <p>There is intentionally no verified range-read method. Playback may choose ranges later, but
 * this boundary only returns complete files whose manifest size and digest have been checked.</p>
 *
 * <p>Reading blocks and runs on a virtual thread.</p>
 */
public final class ReplayArtifactReader {

    private static final String MANIFEST_PATH = "manifest.json";

    private final ReplayStores stores;
    private final ReplayRepository catalog;
    private final ReplayManifestCodec manifestCodec;
    private final ArtifactIntegrityVerifier integrityVerifier;
    private final Path workDirectory;
    private final ReplayDiagnostics diagnostics;

    /**
     * Creates a reader with a private local download workspace.
     *
     * @param stores the stores of this server
     * @param catalog the replay catalog, which knows each replay's store and manifest digest
     * @param manifestCodec manifest codec
     * @param integrityVerifier artifact verifier
     * @param workDirectory private local download workspace
     */
    public ReplayArtifactReader(
            ReplayStores stores,
            ReplayRepository catalog,
            ReplayManifestCodec manifestCodec,
            ArtifactIntegrityVerifier integrityVerifier,
            Path workDirectory) {
        this(
                stores,
                catalog,
                manifestCodec,
                integrityVerifier,
                workDirectory,
                new ReplayDiagnostics());
    }

    public ReplayArtifactReader(
            ReplayStores stores,
            ReplayRepository catalog,
            ReplayManifestCodec manifestCodec,
            ArtifactIntegrityVerifier integrityVerifier,
            Path workDirectory,
            ReplayDiagnostics diagnostics) {
        this.stores = Objects.requireNonNull(stores, "stores");
        this.catalog = Objects.requireNonNull(catalog, "catalog");
        this.manifestCodec = Objects.requireNonNull(manifestCodec, "manifestCodec");
        this.integrityVerifier = Objects.requireNonNull(integrityVerifier, "integrityVerifier");
        this.workDirectory = Objects.requireNonNull(workDirectory, "workDirectory")
                .toAbsolutePath()
                .normalize();
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
    }

    /**
     * Whether a replay has a published manifest, without reading it. One that
     * was never placed in a store has none.
     *
     * @param replay the catalog row of the replay
     * @return whether the commit marker exists
     */
    public boolean isPublished(ReplayRepository.ReplayRow replay) throws IOException {
        Objects.requireNonNull(replay, "replay");
        return replay.store().isPresent()
                && isPublished(replay.replayId(), holding(replay.replayId(), replay.store().get()));
    }

    /**
     * Opens an available replay in the store the catalog names: fetches its
     * manifest and checks it against the catalog.
     *
     * @param replayId replay identity to open
     * @return verified manifest, bound to the store it was read from
     * @throws ReplayNotFoundException when the catalog does not know the replay
     * @throws ReplayStateException when the replay is not available
     */
    public VerifiedReplay openVerified(ReplayId replayId) throws IOException {
        ReplayRepository.ReplayRow replay = catalog.find(Objects.requireNonNull(replayId, "replayId"))
                .orElseThrow(() -> new ReplayNotFoundException(replayId));
        if (replay.status() != RecordingStatus.AVAILABLE) {
            throw new ReplayStateException(replayId, RecordingStatus.AVAILABLE);
        }
        String digest = replay.manifestSha256().orElseThrow(() -> new CorruptReplayArtifactException(
                "available replay has no manifest digest: " + replayId));
        ReplayStorage storage = holding(replayId, replay.store().orElseThrow(
                () -> new CorruptReplayArtifactException("available replay names no store: " + replayId)));
        if (!isPublished(replayId, storage)) {
            throw new CorruptReplayArtifactException("replay manifest is not published: " + replayId);
        }
        Path download = createWorkFile(".manifest-", ".json.part");
        try {
            Path fetched = fetch(storage, replayId, ArtifactKey.of(MANIFEST_PATH), download);
            ReplayManifest manifest = readVerifiedManifest(replayId, fetched, digest);
            requireConsistent(replay, manifest);
            Instant startedAt = replay.startedAt().orElseThrow(() -> new CorruptReplayArtifactException(
                    "available replay has no start: " + replayId));
            return new VerifiedReplay(replayId, manifest, storage, startedAt);
        } finally {
            deleteQuietly(download);
        }
    }

    private static void requireConsistent(ReplayRepository.ReplayRow replay, ReplayManifest manifest)
            throws CorruptReplayArtifactException {
        if (!replay.adapterId().equals(manifest.adapterId())
                || replay.protocolVersion() != manifest.protocolVersion()
                || replay.formatVersion() != manifest.format()
                || replay.payloadVersion() != manifest.payloadVersion()
                || replay.durationNanos() != manifest.durationNanos()) {
            throw new CorruptReplayArtifactException("catalog and replay manifest are inconsistent");
        }
    }

    private boolean isPublished(ReplayId replayId, ReplayStorage storage) throws IOException {
        return stored(replayId, () -> storage.exists(replayId, ArtifactKey.of(MANIFEST_PATH)));
    }

    private ReplayStorage holding(ReplayId replayId, StoreId store) throws IOException {
        return stored(replayId, () -> stores.holding(replayId, store));
    }

    /**
     * Creates an empty scratch file in the reader's work directory, for use as a
     * {@link #fetchVerified} target. A target there lies on the same filesystem as the
     * download, so the atomic move into it works even when the system temp directory
     * is on another device (as {@code /tmp} under WSL is for {@code /mnt/c}).
     *
     * @param prefix file name prefix
     * @param suffix file name suffix
     * @return the new file, the caller deletes it
     * @throws IOException if the file cannot be created
     */
    public Path createWorkFile(String prefix, String suffix) throws IOException {
        Files.createDirectories(workDirectory);
        return Files.createTempFile(workDirectory, prefix, suffix);
    }

    /**
     * Fetches one exact manifest member into a temporary file, verifies it, and atomically moves
     * it to the requested target. Existing targets are not touched when verification fails.
     *
     * @param replay verified replay handle
     * @param artifact exact artifact value from the verified manifest
     * @param target final local playback target
     * @return final target path after integrity verification and atomic replacement
     */
    public Path fetchVerified(VerifiedReplay replay, ArtifactFile artifact, Path target) throws IOException {
        Objects.requireNonNull(replay, "replay");
        Objects.requireNonNull(artifact, "artifact");
        ArtifactFile expected = exactManifestMember(replay.manifest(), artifact);
        Path normalizedTarget = Objects.requireNonNull(target, "target").toAbsolutePath().normalize();
        refuseSymbolicLink(normalizedTarget);
        Path download = createWorkFile(".artifact-", ".download");
        try {
            Path fetched = fetch(replay.storage(), replay.replayId(), ArtifactKey.of(expected.path()), download);
            if (!download.equals(fetched.toAbsolutePath().normalize())) {
                throw new IOException("storage returned an unexpected download path");
            }
            integrityVerifier.verify(download, expected);
            moveAtomically(download, normalizedTarget);
            return normalizedTarget;
        } finally {
            deleteQuietly(download);
        }
    }

    /**
     * Copies one manifest member as the store has it, damaged or not, for a
     * report on the replay.
     *
     * @param replay verified replay handle
     * @param artifact exact artifact value from the verified manifest
     * @param target local target
     * @return whether the store has the artifact
     */
    public boolean copyUnverified(VerifiedReplay replay, ArtifactFile artifact, Path target) throws IOException {
        Objects.requireNonNull(replay, "replay");
        ArtifactKey key = ArtifactKey.of(exactManifestMember(replay.manifest(), artifact).path());
        if (!stored(replay.replayId(), () -> replay.storage().exists(replay.replayId(), key))) {
            return false;
        }
        fetch(replay.storage(), replay.replayId(), key, target);
        return true;
    }

    private Path fetch(ReplayStorage storage, ReplayId replayId, ArtifactKey key, Path target) throws IOException {
        return stored(replayId, () -> storage.fetch(replayId, key, Optional.empty(), target));
    }

    /** Runs a storage operation and types its failure. The exception for a corrupt artifact is not changed. */
    private <T> T stored(ReplayId replayId, ReplayDiagnostics.StorageWork<T> work) throws IOException {
        try {
            return diagnostics.measureStorage(0L, work);
        } catch (CorruptReplayArtifactException | ReplayException failure) {
            throw failure;
        } catch (IOException | RuntimeException failure) {
            throw ReplayStorageException.storage("the storage could not read replay " + replayId, failure);
        }
    }

    private ReplayManifest readVerifiedManifest(ReplayId replayId, Path fetched, String expectedSha256)
            throws IOException {
        Path normalized = fetched.toAbsolutePath().normalize();
        if (!Files.isRegularFile(normalized, LinkOption.NOFOLLOW_LINKS)) {
            throw new CorruptReplayArtifactException("fetched replay manifest is not a regular file");
        }
        try {
            if (!expectedSha256.equals(integrityVerifier.sha256(normalized))) {
                throw new CorruptReplayArtifactException(
                        "replay manifest does not match the digest the catalog recorded");
            }
            ReplayManifest manifest = manifestCodec.read(normalized);
            if (!replayId.toString().equals(manifest.replayId())) {
                throw new CorruptReplayArtifactException(
                        "replay manifest identity does not match requested replay: " + replayId);
            }
            return manifest;
        } catch (UnsupportedReplayFormatException exception) {
            // Not damage: the caller reports what this framework is missing.
            throw exception;
        } catch (CorruptReplayArtifactException exception) {
            throw new CorruptReplayArtifactException(
                    "replay " + replayId + " manifest " + normalized
                            + " is invalid: " + exception.getMessage(), exception);
        } catch (IOException exception) {
            throw new CorruptReplayArtifactException(
                    "replay " + replayId + " manifest " + normalized
                            + " is unavailable or corrupt", exception);
        }
    }

    private static ArtifactFile exactManifestMember(
            ReplayManifest manifest,
            ArtifactFile requested) {
        for (ArtifactFile member : manifest.files()) {
            if (member.equals(requested)) {
                return member;
            }
        }
        throw new IllegalArgumentException("artifact is not an exact member of the verified manifest");
    }

    private static void refuseSymbolicLink(Path target) throws IOException {
        if (Files.isSymbolicLink(target)) {
            throw new IOException("refusing to replace symbolic-link target: " + target);
        }
    }

    private static void moveAtomically(Path source, Path target) throws IOException {
        refuseSymbolicLink(target);
        Path parent = target.getParent();
        if (parent == null) {
            throw new IOException("target must have a parent directory");
        }
        Files.createDirectories(parent);
        Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    private static void deleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
            // A failed cleanup must never replace the original storage or integrity failure.
        }
    }

    /**
     * Immutable handle proving that the requested manifest matched its replay identity.
     *
     * @param replayId the replay
     * @param manifest its manifest
     * @param storage the storage of the store the manifest was read from, where every member lies
     * @param startedAt the time of position zero, which only the catalog knows
     */
    public record VerifiedReplay(
            ReplayId replayId, ReplayManifest manifest, ReplayStorage storage, Instant startedAt) {

        /** Validates the identity binding retained by this handle. */
        public VerifiedReplay {
            Objects.requireNonNull(replayId, "replayId");
            Objects.requireNonNull(manifest, "manifest");
            Objects.requireNonNull(storage, "storage");
            Objects.requireNonNull(startedAt, "startedAt");
            if (!replayId.toString().equals(manifest.replayId())) {
                throw new IllegalArgumentException("manifest does not belong to replayId");
            }
        }
    }
}
