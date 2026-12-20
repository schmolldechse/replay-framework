package dev.voldechse.replayframework.core.artifact;

import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.core.diagnostics.ReplayDiagnostics;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.manifest.ReplayManifest.ArtifactFile;
import dev.voldechse.replayframework.format.track.TrackSpec;
import dev.voldechse.replayframework.format.manifest.ReplayManifest.ArtifactType;
import dev.voldechse.replayframework.format.manifest.ReplayManifestCodec;
import dev.voldechse.replayframework.storage.ArtifactKey;
import dev.voldechse.replayframework.storage.ReplayStorage;
import dev.voldechse.replayframework.storage.StagingReplay;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import dev.voldechse.replayframework.format.ReplayFormatVersions;
import java.util.Locale;
import java.util.Optional;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Builds and atomically publishes a replay artifact set.
 *
 * <p>The manifest is the commit marker. All replay files are uploaded, a few at a time, from the
 * sealed files of the recording; then {@code manifest.json} is uploaded, and only then is the
 * opaque storage staging handle published. A failed chain never invokes
 * {@link ReplayStorage#publish(StagingReplay)}.</p>
 */
public final class ReplayArtifactPublisher {

    private static final String MANIFEST_PATH = "manifest.json";
    /** How many artifacts are described and uploaded at the same time. */
    private static final int UPLOAD_PARALLELISM = 4;
    private static final Duration STALE_WORK_GRACE = Duration.ofHours(1);

    private final ReplayStorage storage;
    private final ReplayManifestCodec manifestCodec;
    private final ArtifactIntegrityVerifier integrityVerifier;
    private final Executor executor;
    private final Path workDirectory;
    private final ReplayDiagnostics diagnostics;
    private final Clock clock;

    /**
     * Creates a publisher whose blocking file work is isolated from the server thread.
     *
     * @param storage asynchronous storage port
     * @param manifestCodec manifest codec
     * @param integrityVerifier artifact metadata verifier
     * @param executor executor for local file work and continuation scheduling
     * @param workDirectory private local directory for generated commit markers
     */
    public ReplayArtifactPublisher(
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

    public ReplayArtifactPublisher(
            ReplayStorage storage,
            ReplayManifestCodec manifestCodec,
            ArtifactIntegrityVerifier integrityVerifier,
            Executor executor,
            Path workDirectory,
            ReplayDiagnostics diagnostics) {
        this(storage, manifestCodec, integrityVerifier, executor, workDirectory, diagnostics,
                Clock.systemUTC());
    }

    public ReplayArtifactPublisher(
            ReplayStorage storage,
            ReplayManifestCodec manifestCodec,
            ArtifactIntegrityVerifier integrityVerifier,
            Executor executor,
            Path workDirectory,
            ReplayDiagnostics diagnostics,
            Clock clock) {
        this.storage = Objects.requireNonNull(storage, "storage");
        this.manifestCodec = Objects.requireNonNull(manifestCodec, "manifestCodec");
        this.integrityVerifier = Objects.requireNonNull(integrityVerifier, "integrityVerifier");
        this.executor = Objects.requireNonNull(executor, "executor");
        this.workDirectory = Objects.requireNonNull(workDirectory, "workDirectory")
                .toAbsolutePath()
                .normalize();
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
        this.clock = Objects.requireNonNull(clock, "clock");
        cleanupStaleWorkDirectories();
    }

    /**
     * Stages, describes and uploads a complete replay, then publishes it atomically.
     *
     * @param request immutable replay publication input
     * @return the published manifest and its digest, returned only after the storage publish
     *     operation completes
     */
    public CompletionStage<PublishedReplay> publish(PublishRequest request) {
        Objects.requireNonNull(request, "request");
        return CompletableFuture.supplyAsync(
                        () -> createWorkDirectory(request.replayId()),
                        executor)
                .thenCompose(work -> {
                    CompletionStage<PublishedReplay> publication;
                    try {
                        publication = publishInto(work, request);
                    } catch (Throwable failure) {
                        deleteWorkDirectory(work);
                        return CompletableFuture.failedFuture(failure);
                    }
                    return publication.whenComplete(
                            (published, failure) -> deleteWorkDirectory(work));
                });
    }

    /**
     * A replay whose manifest is already published was committed by an earlier attempt whose caller
     * did not learn of it; it is not uploaded again. Whatever else an earlier attempt left behind is
     * removed first, so a retry starts from a clean staging area.
     */
    private CompletionStage<PublishedReplay> publishInto(Path work, PublishRequest request) {
        return storage.exists(request.replayId(), ArtifactKey.of(MANIFEST_PATH))
                .thenCompose(published -> published
                        ? describeOnly(work, request)
                        : storage.delete(request.replayId())
                                .thenCompose(ignored -> stageAndUpload(work, request)));
    }

    private CompletionStage<PublishedReplay> describeOnly(Path work, PublishRequest request) {
        return CompletableFuture.supplyAsync(
                        () -> artifactSpecs(request).stream().map(this::describe).toList(), executor)
                .thenCompose(files -> writeManifest(work, request, files));
    }

    private CompletionStage<PublishedReplay> stageAndUpload(Path work, PublishRequest request) {
        return storage.stage(request.replayId())
                .thenCompose(staging -> validateStaging(staging, request.replayId())
                        .thenCompose(ignored -> uploadArtifacts(staging, artifactSpecs(request)))
                        .thenCompose(files -> writeManifest(work, request, files)
                                .thenCompose(published -> measuredPut(
                                        staging,
                                        ArtifactKey.of(MANIFEST_PATH),
                                        work.resolve(MANIFEST_PATH))
                                        .thenCompose(ignored -> storage.publish(staging))
                                        .thenApply(ignored -> published))));
    }

    private CompletionStage<Void> validateStaging(StagingReplay staging, ReplayId replayId) {
        Objects.requireNonNull(staging, "storage returned null staging handle");
        if (!replayId.equals(staging.replayId())) {
            return CompletableFuture.failedFuture(
                    new IllegalStateException("storage returned a staging handle for another replay"));
        }
        return CompletableFuture.completedFuture(null);
    }

    /**
     * Describes and uploads the artifacts, at most {@link #UPLOAD_PARALLELISM} at a time. The files
     * are read where the recording sealed them: they are written once and never changed, and the
     * integrity verifier refuses anything but a regular file. The first failure stops the workers
     * from starting further artifacts.
     */
    private CompletionStage<List<ArtifactFile>> uploadArtifacts(
            StagingReplay staging, List<ArtifactSpec> specs) {
        ArtifactFile[] files = new ArtifactFile[specs.size()];
        AtomicInteger next = new AtomicInteger();
        AtomicBoolean failed = new AtomicBoolean();
        List<CompletableFuture<Void>> workers = new ArrayList<>();
        for (int worker = 0; worker < Math.min(UPLOAD_PARALLELISM, specs.size()); worker++) {
            workers.add(uploadNext(staging, specs, files, next, failed));
        }
        return CompletableFuture.allOf(workers.toArray(CompletableFuture[]::new))
                .thenApply(ignored -> List.of(files));
    }

    private CompletableFuture<Void> uploadNext(
            StagingReplay staging,
            List<ArtifactSpec> specs,
            ArtifactFile[] files,
            AtomicInteger next,
            AtomicBoolean failed) {
        int position = next.getAndIncrement();
        if (failed.get() || position >= specs.size()) {
            return CompletableFuture.completedFuture(null);
        }
        ArtifactSpec spec = specs.get(position);
        return CompletableFuture.supplyAsync(() -> describe(spec), executor)
                .thenCompose(file -> measuredPut(staging, ArtifactKey.of(file.path()), spec.source())
                        .thenApply(ignored -> file))
                .whenComplete((file, failure) -> {
                    if (failure != null) {
                        failed.set(true);
                    } else {
                        files[position] = file;
                    }
                })
                .thenCompose(ignored -> uploadNext(staging, specs, files, next, failed));
    }

    private CompletionStage<Void> measuredPut(
            StagingReplay staging,
            ArtifactKey key,
            Path source) {
        final long size;
        try {
            size = Files.size(source);
        } catch (IOException failure) {
            return CompletableFuture.failedFuture(failure);
        }
        ReplayDiagnostics.StorageOperation operation = diagnostics.beginStorageOperation(size);
        final CompletionStage<Void> put;
        try {
            put = Objects.requireNonNull(storage.put(staging, key, source), "storage.put result");
        } catch (Throwable failure) {
            operation.fail();
            return CompletableFuture.failedFuture(failure);
        }
        return put.whenComplete((ignored, failure) -> {
            if (failure == null) {
                operation.complete();
            } else {
                operation.fail();
            }
        });
    }

    private ArtifactFile describe(ArtifactSpec spec) {
        try {
            return integrityVerifier.describe(spec.type(), spec.path(), spec.source(), spec.feature());
        } catch (IOException exception) {
            throw new ArtifactPublicationException(
                "could not describe replay artifact " + spec.path(), exception);
        }
    }

    private CompletionStage<PublishedReplay> writeManifest(
            Path work,
            PublishRequest request,
            List<ArtifactFile> files) {
        return CompletableFuture.supplyAsync(() -> {
            ReplayManifest manifest = new ReplayManifest(
                    ReplayFormatVersions.Artifact.MANIFEST.current(),
                    java.util.Set.of(),
                    request.featureFiles().stream().map(FeatureFile::feature)
                            .collect(java.util.stream.Collectors.toSet()),
                    request.replayId().toString(),
                    request.adapterId(),
                    request.protocolVersion(),
                    request.registryFingerprint(),
                    request.payloadVersion(),
                    request.durationNanos(),
                    request.barriers(),
                    request.tracks().stream().map(TrackFiles::spec).toList(),
                    files);
            try {
                manifestCodec.write(work.resolve(MANIFEST_PATH), manifest);
                return new PublishedReplay(
                        manifest, integrityVerifier.sha256(work.resolve(MANIFEST_PATH)));
            } catch (IOException exception) {
                throw new ArtifactPublicationException("could not write replay manifest", exception);
            }
        }, executor);
    }

    private Path createWorkDirectory(ReplayId replayId) {
        try {
            Files.createDirectories(workDirectory);
            return Files.createTempDirectory(
                    workDirectory,
                    ".publish-" + replayId + "-");
        } catch (IOException exception) {
            throw new ArtifactPublicationException("could not create publisher work directory", exception);
        }
    }

    private void cleanupStaleWorkDirectories() {
        if (!Files.isDirectory(workDirectory, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        Instant cutoff = clock.instant().minus(STALE_WORK_GRACE);
        try (var paths = Files.list(workDirectory)) {
            paths.filter(path -> Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS))
                    .filter(path -> path.getFileName().toString().startsWith(".publish-"))
                    .filter(path -> lastModified(path).map(modified -> modified.isBefore(cutoff))
                            .orElse(false))
                    .forEach(this::deleteWorkDirectory);
        } catch (IOException ignored) {
            // A failed stale scan must not prevent the publisher from starting.
        }
    }

    private static Optional<Instant> lastModified(Path path) {
        try {
            return Optional.of(Files.getLastModifiedTime(path, LinkOption.NOFOLLOW_LINKS).toInstant());
        } catch (IOException failure) {
            return Optional.empty();
        }
    }

    private void deleteWorkDirectory(Path work) {
        try (var paths = Files.walk(work)) {
            paths.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // A successful storage commit must not be reported as failed because cleanup is best effort.
                }
            });
        } catch (IOException ignored) {
            // Failed cleanup leaves only the publisher-owned diagnostic directory behind.
        }
    }

    private static List<ArtifactSpec> artifactSpecs(PublishRequest request) {
        List<ArtifactSpec> specs = new ArrayList<>();
        for (TrackFiles track : request.tracks()) {
            String directory = track.spec().directory();
            for (int index = 0; index < track.segmentFiles().size(); index++) {
                specs.add(new ArtifactSpec(
                        ArtifactType.SEGMENT,
                        String.format(Locale.ROOT, "%s/segments/%08d.segment", directory, index),
                        track.segmentFiles().get(index)));
            }
            for (Map.Entry<Integer, Path> checkpoint : track.checkpointFiles().entrySet()) {
                specs.add(new ArtifactSpec(
                        ArtifactType.CHECKPOINT,
                        String.format(Locale.ROOT, "%s/checkpoints/%08d.checkpoint", directory, checkpoint.getKey()),
                        checkpoint.getValue()));
            }
            specs.add(new ArtifactSpec(ArtifactType.INDEX, directory + "/index.bin", track.indexFile()));
        }
        for (FeatureFile file : request.featureFiles()) {
            specs.add(new ArtifactSpec(ArtifactType.FEATURE, file.path(), file.source(), Optional.of(file.feature())));
        }
        return List.copyOf(specs);
    }

    /**
     * One file of an optional feature.
     *
     * @param feature the feature
     * @param path the file's path in the replay, outside the track directories
     * @param source the local file
     */
    public record FeatureFile(String feature, String path, Path source) {

        /** Validates and normalizes the file. */
        public FeatureFile {
            Objects.requireNonNull(feature, "feature");
            Objects.requireNonNull(path, "path");
            source = PublishRequest.normalizeSource(source, "source");
        }
    }

    /**
     * The local files of one track.
     *
     * @param spec the track
     * @param indexFile its index
     * @param segmentFiles its segments in playback order
     * @param checkpointFiles its checkpoint files by barrier ordinal; a barrier at which the track
     *     had no content has none
     */
    public record TrackFiles(
            TrackSpec spec,
            Path indexFile,
            List<Path> segmentFiles,
            Map<Integer, Path> checkpointFiles) {

        /** Validates and snapshots the track's files. */
        public TrackFiles {
            Objects.requireNonNull(spec, "spec");
            indexFile = PublishRequest.normalizeSource(indexFile, "indexFile");
            segmentFiles = PublishRequest.normalizeSources(segmentFiles, "segmentFiles");
            Map<Integer, Path> normalized = new TreeMap<>();
            Objects.requireNonNull(checkpointFiles, "checkpointFiles")
                    .forEach((ordinal, source) -> normalized.put(
                            Objects.requireNonNull(ordinal, "checkpoint ordinal"),
                            PublishRequest.normalizeSource(source, "checkpointFiles contains null")));
            checkpointFiles = Collections.unmodifiableMap(normalized);
        }
    }

    /**
     * A published replay.
     *
     * @param manifest the manifest that committed the replay
     * @param manifestSha256 the lowercase SHA-256 of the manifest file as stored
     */
    public record PublishedReplay(ReplayManifest manifest, String manifestSha256) {

        /** Validates the result. */
        public PublishedReplay {
            Objects.requireNonNull(manifest, "manifest");
            Objects.requireNonNull(manifestSha256, "manifestSha256");
        }
    }

    /**
     * Immutable input to one publication attempt.
     *
     * @param replayId replay identity
     * @param adapterId producing adapter identifier
     * @param protocolVersion Minecraft protocol version
     * @param registryFingerprint adapter registry fingerprint
     * @param payloadVersion adapter payload version
     * @param durationNanos recorded replay duration
     * @param barriers the shared checkpoint barrier timeline
     * @param tracks the replay's tracks with their files; at least one
     * @param featureFiles files of optional features, such as {@code diagnostics.json}
     */
    public record PublishRequest(
            ReplayId replayId,
            String adapterId,
            int protocolVersion,
            String registryFingerprint,
            int payloadVersion,
            long durationNanos,
            BarrierTimeline barriers,
            List<TrackFiles> tracks,
            List<FeatureFile> featureFiles) {

        /** Creates a request without feature files. */
        public PublishRequest(
                ReplayId replayId,
                String adapterId,
                int protocolVersion,
                String registryFingerprint,
                int payloadVersion,
                long durationNanos,
                BarrierTimeline barriers,
                List<TrackFiles> tracks) {
            this(replayId, adapterId, protocolVersion, registryFingerprint, payloadVersion,
                    durationNanos, barriers, tracks, List.of());
        }

        /** Creates a request without feature files and with a single initial barrier. */
        public PublishRequest(
                ReplayId replayId,
                String adapterId,
                int protocolVersion,
                String registryFingerprint,
                int payloadVersion,
                long durationNanos,
                List<TrackFiles> tracks) {
            this(replayId, adapterId, protocolVersion, registryFingerprint, payloadVersion,
                    durationNanos, BarrierTimeline.ofTimes(List.of(0L)), tracks, List.of());
        }

        /** Creates a request with feature files and a single initial barrier. */
        public PublishRequest(
                ReplayId replayId,
                String adapterId,
                int protocolVersion,
                String registryFingerprint,
                int payloadVersion,
                long durationNanos,
                List<TrackFiles> tracks,
                List<FeatureFile> featureFiles) {
            this(replayId, adapterId, protocolVersion, registryFingerprint, payloadVersion,
                    durationNanos, BarrierTimeline.ofTimes(List.of(0L)), tracks, featureFiles);
        }

        /** Validates and snapshots publication input. */
        public PublishRequest {
            Objects.requireNonNull(replayId, "replayId");
            Objects.requireNonNull(adapterId, "adapterId");
            if (adapterId.isEmpty()) {
                throw new IllegalArgumentException("adapterId must not be empty");
            }
            if (protocolVersion < 0) {
                throw new IllegalArgumentException("protocolVersion must not be negative");
            }
            Objects.requireNonNull(registryFingerprint, "registryFingerprint");
            if (registryFingerprint.isEmpty()) {
                throw new IllegalArgumentException("registryFingerprint must not be empty");
            }
            if (payloadVersion < 0) {
                throw new IllegalArgumentException("payloadVersion must not be negative");
            }
            if (durationNanos < 0L) {
                throw new IllegalArgumentException("durationNanos must not be negative");
            }
            Objects.requireNonNull(barriers, "barriers");
            tracks = List.copyOf(Objects.requireNonNull(tracks, "tracks"));
            if (tracks.isEmpty()) {
                throw new IllegalArgumentException("at least one track is required");
            }
            featureFiles = List.copyOf(Objects.requireNonNull(featureFiles, "featureFiles"));
        }

        private static Path normalizeSource(Path source, String field) {
            Objects.requireNonNull(source, field);
            return source.toAbsolutePath().normalize();
        }

        private static List<Path> normalizeSources(List<Path> sources, String field) {
            Objects.requireNonNull(sources, field);
            List<Path> normalized = new ArrayList<>(sources.size());
            for (Path source : sources) {
                normalized.add(normalizeSource(source, field + " contains null"));
            }
            return List.copyOf(normalized);
        }
    }

    private record ArtifactSpec(ArtifactType type, String path, Path source, Optional<String> feature) {
        ArtifactSpec(ArtifactType type, String path, Path source) {
            this(type, path, source, Optional.empty());
        }
    }

    /** Runtime wrapper preserving the failed publication's checked cause in the async chain. */
    private static final class ArtifactPublicationException extends RuntimeException {

        private ArtifactPublicationException(String message, IOException cause) {
            super(message, cause);
        }
    }
}
