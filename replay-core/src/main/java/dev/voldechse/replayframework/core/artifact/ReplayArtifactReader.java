package dev.voldechse.replayframework.core.artifact;

import dev.voldechse.replayframework.api.replay.ReplayStateException;
import dev.voldechse.replayframework.api.failure.ReplayException;
import dev.voldechse.replayframework.api.failure.ReplayStorageException;
import dev.voldechse.replayframework.api.replay.ReplayNotFoundException;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.core.diagnostics.ReplayDiagnostics;
import dev.voldechse.replayframework.core.port.ReplayRepository;
import dev.voldechse.replayframework.format.CorruptReplayArtifactException;
import dev.voldechse.replayframework.format.UnsupportedReplayFormatException;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.manifest.ReplayManifest.ArtifactFile;
import dev.voldechse.replayframework.format.manifest.ReplayManifestCodec;
import dev.voldechse.replayframework.storage.ArtifactKey;
import dev.voldechse.replayframework.storage.ReplayStorage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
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

    private final ReplayStorage storage;
    private final ReplayManifestCodec manifestCodec;
    private final ArtifactIntegrityVerifier integrityVerifier;
    private final Path workDirectory;
    private final ReplayDiagnostics diagnostics;

    /**
     * Creates a reader with a private local download workspace.
     *
     * @param storage storage port
     * @param manifestCodec manifest codec
     * @param integrityVerifier artifact verifier
     * @param workDirectory private local download workspace
     */
    public ReplayArtifactReader(
            ReplayStorage storage,
            ReplayManifestCodec manifestCodec,
            ArtifactIntegrityVerifier integrityVerifier,
            Path workDirectory) {
        this(
                storage,
                manifestCodec,
                integrityVerifier,
                workDirectory,
                new ReplayDiagnostics());
    }

    public ReplayArtifactReader(
            ReplayStorage storage,
            ReplayManifestCodec manifestCodec,
            ArtifactIntegrityVerifier integrityVerifier,
            Path workDirectory,
            ReplayDiagnostics diagnostics) {
        this.storage = Objects.requireNonNull(storage, "storage");
        this.manifestCodec = Objects.requireNonNull(manifestCodec, "manifestCodec");
        this.integrityVerifier = Objects.requireNonNull(integrityVerifier, "integrityVerifier");
        this.workDirectory = Objects.requireNonNull(workDirectory, "workDirectory")
                .toAbsolutePath()
                .normalize();
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
    }

    /**
     * The manifest digest the catalog recorded for an available replay.
     *
     * @param repository the replay catalog
     * @param replayId replay identity
     * @return the digest to pass to {@link #openVerified(ReplayId, String)}
     * @throws IOException when the catalog knows no digest of the replay
     */
    public static String catalogDigest(ReplayRepository repository, ReplayId replayId) throws IOException {
        ReplayRepository.ReplayRow replay = repository.find(Objects.requireNonNull(replayId, "replayId"))
                .orElseThrow(() -> new ReplayNotFoundException(replayId));
        if (replay.status() != RecordingStatus.AVAILABLE) {
            throw new ReplayStateException(replayId, RecordingStatus.AVAILABLE);
        }
        return replay.manifestSha256().orElseThrow(() -> new CorruptReplayArtifactException(
                "available replay has no manifest digest: " + replayId));
    }

    /**
     * Whether a replay has a published manifest, without reading it.
     *
     * @param replayId replay identity
     * @return whether the commit marker exists
     */
    public boolean isPublished(ReplayId replayId) throws IOException {
        Objects.requireNonNull(replayId, "replayId");
        return stored(replayId, () -> storage.exists(replayId, ArtifactKey.of(MANIFEST_PATH)));
    }

    /**
     * Fetches and validates the replay commit marker.
     *
     * @param replayId replay identity to open
     * @param expectedManifestSha256 the lowercase SHA-256 of the manifest the catalog recorded
     *     when it published the replay; any other manifest is rejected as corrupt
     * @return verified manifest and its replay identity
     */
    public VerifiedReplay openVerified(ReplayId replayId, String expectedManifestSha256) throws IOException {
        Objects.requireNonNull(replayId, "replayId");
        Objects.requireNonNull(expectedManifestSha256, "expectedManifestSha256");
        if (!isPublished(replayId)) {
            throw new CorruptReplayArtifactException("replay manifest is not published: " + replayId);
        }
        Path download = createWorkFile(".manifest-", ".json.part");
        try {
            Path fetched = fetch(replayId, ArtifactKey.of(MANIFEST_PATH), download);
            return readVerifiedManifest(replayId, fetched, expectedManifestSha256);
        } finally {
            deleteQuietly(download);
        }
    }

    /**
     * Creates an empty scratch file in the reader's work directory, for use as a
     * {@link #fetchVerified} target. A target there lies on the same filesystem as the
     * download, so the atomic move into it works even when the system temp directory
     * is on another device (as {@code /tmp} under WSL is for {@code /mnt/c}).
     *
     * @param prefix file name prefix
     * @param suffix file name suffix
     * @return the new file; the caller deletes it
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
            Path fetched = fetch(replay.replayId(), ArtifactKey.of(expected.path()), download);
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

    private Path fetch(ReplayId replayId, ArtifactKey key, Path target) throws IOException {
        return stored(replayId, () -> storage.fetch(replayId, key, Optional.empty(), target));
    }

    /** Runs a storage operation and types its failure; a corrupt artifact stays what it is. */
    private <T> T stored(ReplayId replayId, ReplayDiagnostics.StorageWork<T> work) throws IOException {
        try {
            return diagnostics.measureStorage(0L, work);
        } catch (CorruptReplayArtifactException | ReplayException failure) {
            throw failure;
        } catch (IOException | RuntimeException failure) {
            throw ReplayStorageException.storage("the storage could not read replay " + replayId, failure);
        }
    }

    private VerifiedReplay readVerifiedManifest(ReplayId replayId, Path fetched, String expectedSha256)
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
            return new VerifiedReplay(replayId, manifest);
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

    /** Immutable handle proving that the requested manifest matched its replay identity. */
    public record VerifiedReplay(ReplayId replayId, ReplayManifest manifest) {

        /** Validates the identity binding retained by this handle. */
        public VerifiedReplay {
            Objects.requireNonNull(replayId, "replayId");
            Objects.requireNonNull(manifest, "manifest");
            if (!replayId.toString().equals(manifest.replayId())) {
                throw new IllegalArgumentException("manifest does not belong to replayId");
            }
        }
    }
}
