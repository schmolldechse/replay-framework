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
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;

/**
 * Reads only committed replay artifacts and verifies every downloaded member before exposing it.
 *
 * <p>There is intentionally no verified range-read method. Playback may choose ranges later, but
 * this boundary only returns complete files whose manifest size and digest have been checked.</p>
 */
public final class ReplayArtifactReader {

    private static final String MANIFEST_PATH = "manifest.json";

    private final ReplayStorage storage;
    private final ReplayManifestCodec manifestCodec;
    private final ArtifactIntegrityVerifier integrityVerifier;
    private final Executor executor;
    private final Path workDirectory;
    private final ReplayDiagnostics diagnostics;

    /**
     * Creates a reader with a private local download workspace.
     *
     * @param storage asynchronous storage port
     * @param manifestCodec manifest codec
     * @param integrityVerifier artifact verifier
     * @param executor executor for local file work
     * @param workDirectory private local download workspace
     */
    public ReplayArtifactReader(
            ReplayStorage storage,
            ReplayManifestCodec manifestCodec,
            ArtifactIntegrityVerifier integrityVerifier,
            Executor executor,
            Path workDirectory) {
        this(
                storage,
                manifestCodec,
                integrityVerifier,
                executor,
                workDirectory,
                new ReplayDiagnostics());
    }

    public ReplayArtifactReader(
            ReplayStorage storage,
            ReplayManifestCodec manifestCodec,
            ArtifactIntegrityVerifier integrityVerifier,
            Executor executor,
            Path workDirectory,
            ReplayDiagnostics diagnostics) {
        this.storage = Objects.requireNonNull(storage, "storage");
        this.manifestCodec = Objects.requireNonNull(manifestCodec, "manifestCodec");
        this.integrityVerifier = Objects.requireNonNull(integrityVerifier, "integrityVerifier");
        this.executor = Objects.requireNonNull(executor, "executor");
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
     * @return the digest to pass to {@link #openVerified(ReplayId, String)}; fails when the replay
     *     is unknown or not available
     */
    public static CompletionStage<String> catalogDigest(ReplayRepository repository, ReplayId replayId) {
        Objects.requireNonNull(repository, "repository");
        Objects.requireNonNull(replayId, "replayId");
        return repository.find(replayId).thenApply(row -> {
            ReplayRepository.ReplayRow replay = row.orElseThrow(
                    () -> new ReplayNotFoundException(replayId));
            if (replay.status() != RecordingStatus.AVAILABLE) {
                throw new ReplayStateException(replayId, RecordingStatus.AVAILABLE);
            }
            return replay.manifestSha256().orElseThrow(() -> new CompletionException(
                    new CorruptReplayArtifactException(
                            "available replay has no manifest digest: " + replayId)));
        });
    }

    /**
     * Whether a replay has a published manifest, without reading it.
     *
     * @param replayId replay identity
     * @return whether the commit marker exists
     */
    public CompletionStage<Boolean> isPublished(ReplayId replayId) {
        return measuredExists(Objects.requireNonNull(replayId, "replayId"), ArtifactKey.of(MANIFEST_PATH));
    }

    /**
     * Fetches and validates the replay commit marker.
     *
     * @param replayId replay identity to open
     * @param expectedManifestSha256 the lowercase SHA-256 of the manifest the catalog recorded
     *     when it published the replay; any other manifest is rejected as corrupt
     * @return verified manifest and its replay identity
     */
    public CompletionStage<VerifiedReplay> openVerified(ReplayId replayId, String expectedManifestSha256) {
        Objects.requireNonNull(replayId, "replayId");
        Objects.requireNonNull(expectedManifestSha256, "expectedManifestSha256");
        return CompletableFuture.supplyAsync(this::createManifestDownload, executor)
                .thenCompose(manifestTarget -> measuredExists(replayId, ArtifactKey.of(MANIFEST_PATH))
                        .thenCompose(exists -> {
                            if (!exists) {
                                deleteQuietly(manifestTarget);
                                return CompletableFuture.failedFuture(
                                        new CorruptReplayArtifactException(
                                                "replay manifest is not published: " + replayId));
                            }
                            return measuredFetch(
                                            replayId,
                                            ArtifactKey.of(MANIFEST_PATH),
                                            Optional.empty(),
                                            manifestTarget)
                                    .thenApplyAsync(fetched -> readVerifiedManifest(
                                            replayId, fetched, expectedManifestSha256), executor)
                                    .whenComplete((ignored, failure) -> deleteQuietly(manifestTarget));
                        }));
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
    public CompletionStage<Path> fetchVerified(
            VerifiedReplay replay,
            ArtifactFile artifact,
            Path target) {
        Objects.requireNonNull(replay, "replay");
        Objects.requireNonNull(artifact, "artifact");
        Objects.requireNonNull(target, "target");
        ArtifactFile expected = exactManifestMember(replay.manifest(), artifact);
        Path normalizedTarget = target.toAbsolutePath().normalize();

        return CompletableFuture.supplyAsync(
                        () -> createArtifactDownload(normalizedTarget),
                        executor)
                .thenCompose(download -> measuredFetch(
                                replay.replayId(),
                                ArtifactKey.of(expected.path()),
                                Optional.empty(),
                                download)
                        .thenCompose(fetched -> CompletableFuture.runAsync(
                                () -> verifyDownloaded(download, fetched, expected),
                                executor))
                        .thenCompose(ignored -> CompletableFuture.runAsync(
                                () -> moveAtomically(download, normalizedTarget),
                                executor))
                        .thenApply(ignored -> normalizedTarget)
                        .whenComplete((ignored, failure) -> deleteQuietly(download)));
    }

    /** Types what the storage backend reports; a corrupt artifact stays what it is. */
    private static <T> CompletionStage<T> stored(ReplayId replayId, CompletionStage<T> stage) {
        return stage.exceptionallyCompose(failure -> {
            Throwable cause = failure instanceof CompletionException && failure.getCause() != null
                    ? failure.getCause()
                    : failure;
            return CompletableFuture.failedFuture(
                    cause instanceof CorruptReplayArtifactException || cause instanceof ReplayException
                            ? cause
                            : ReplayStorageException.storage(
                                    "the storage could not read replay " + replayId, cause));
        });
    }

    private CompletionStage<Boolean> measuredExists(ReplayId replayId, ArtifactKey key) {
        ReplayDiagnostics.StorageOperation operation = diagnostics.beginStorageOperation(0L);
        final CompletionStage<Boolean> exists;
        try {
            exists = Objects.requireNonNull(storage.exists(replayId, key), "storage.exists result");
        } catch (Throwable failure) {
            operation.fail();
            return CompletableFuture.failedFuture(failure);
        }
        return stored(replayId, exists.whenComplete((ignored, failure) -> {
            if (failure == null) {
                operation.complete();
            } else {
                operation.fail();
            }
        }));
    }

    private CompletionStage<Path> measuredFetch(
            ReplayId replayId,
            ArtifactKey key,
            Optional<dev.voldechse.replayframework.storage.ByteRange> range,
            Path target) {
        ReplayDiagnostics.StorageOperation operation = diagnostics.beginStorageOperation(0L);
        final CompletionStage<Path> fetch;
        try {
            fetch = Objects.requireNonNull(
                    storage.fetch(replayId, key, range, target), "storage.fetch result");
        } catch (Throwable failure) {
            operation.fail();
            return CompletableFuture.failedFuture(failure);
        }
        return stored(replayId, fetch.whenComplete((ignored, failure) -> {
            if (failure == null) {
                operation.complete();
            } else {
                operation.fail();
            }
        }));
    }

    private VerifiedReplay readVerifiedManifest(ReplayId replayId, Path fetched, String expectedSha256) {
        Path normalized = fetched.toAbsolutePath().normalize();
        if (!Files.isRegularFile(normalized, LinkOption.NOFOLLOW_LINKS)
                || Files.isSymbolicLink(normalized)) {
            throw new CompletionException(new CorruptReplayArtifactException(
                    "fetched replay manifest is not a regular file"));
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
            throw new CompletionException(exception);
        } catch (CorruptReplayArtifactException exception) {
            throw new CompletionException(new CorruptReplayArtifactException(
                    "replay " + replayId + " manifest " + normalized
                            + " is invalid: " + exception.getMessage(), exception));
        } catch (IOException exception) {
            throw new CompletionException(new CorruptReplayArtifactException(
                    "replay " + replayId + " manifest " + normalized
                            + " is unavailable or corrupt", exception));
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

    private void verifyDownloaded(Path expectedDownload, Path fetched, ArtifactFile expected) {
        Path normalizedFetched = fetched.toAbsolutePath().normalize();
        if (!expectedDownload.equals(normalizedFetched)) {
            throw new ArtifactReadException("storage returned an unexpected download path");
        }
        try {
            integrityVerifier.verify(expectedDownload, expected);
        } catch (CorruptReplayArtifactException exception) {
            throw new CompletionException(exception);
        } catch (IOException exception) {
            throw new CompletionException(exception);
        }
    }

    private void moveAtomically(Path source, Path target) {
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS) && Files.isSymbolicLink(target)) {
            throw new ArtifactReadException("refusing to replace symbolic-link target: " + target);
        }
        try {
            Path parent = target.getParent();
            if (parent == null) {
                throw new IOException("target must have a parent directory");
            }
            Files.createDirectories(parent);
            Files.move(
                    source,
                    target,
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException exception) {
            throw new ArtifactReadException(
                    "filesystem does not support atomic replay artifact replacement", exception);
        } catch (IOException exception) {
            throw new ArtifactReadException("could not commit downloaded replay artifact", exception);
        }
    }

    private Path createManifestDownload() {
        try {
            Files.createDirectories(workDirectory);
            return Files.createTempFile(workDirectory, ".manifest-", ".json.part");
        } catch (IOException exception) {
            throw new ArtifactReadException("could not create manifest download", exception);
        }
    }

    private Path createArtifactDownload(Path target) {
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS) && Files.isSymbolicLink(target)) {
            throw new ArtifactReadException("refusing to replace symbolic-link target: " + target);
        }
        try {
            Files.createDirectories(workDirectory);
            return Files.createTempFile(workDirectory, ".artifact-", ".download");
        } catch (IOException exception) {
            throw new ArtifactReadException("could not create artifact download", exception);
        }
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

    private static final class ArtifactReadException extends RuntimeException {

        private ArtifactReadException(String message) {
            super(message);
        }

        private ArtifactReadException(String message, IOException cause) {
            super(message, cause);
        }

        private ArtifactReadException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
