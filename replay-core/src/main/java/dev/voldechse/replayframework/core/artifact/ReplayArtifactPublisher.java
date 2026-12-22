package dev.voldechse.replayframework.core.artifact;

import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.core.async.Parallel;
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
import java.util.Locale;
import java.util.Optional;
import java.util.Objects;

/**
 * Builds and atomically publishes a replay artifact set.
 *
 * <p>The manifest is the commit marker. All replay files are uploaded, a few at a time, from the
 * sealed files of the recording; then {@code manifest.json} is uploaded, and only then is the
 * opaque storage staging handle published. After a failure {@link ReplayStorage#publish} is never
 * called.</p>
 *
 * <p>Publishing blocks and runs on a virtual thread.</p>
 */
public final class ReplayArtifactPublisher {

    private static final String MANIFEST_PATH = "manifest.json";
    /** How many artifacts are described and uploaded at the same time. */
    private static final int UPLOAD_PARALLELISM = 4;
    private static final Duration STALE_WORK_GRACE = Duration.ofHours(1);

    private final ReplayStorage storage;
    private final ReplayManifestCodec manifestCodec;
    private final ArtifactIntegrityVerifier integrityVerifier;
    private final Path workDirectory;
    private final ReplayDiagnostics diagnostics;
    private final Clock clock;

    /**
     * Creates a publisher.
     *
     * @param storage storage port
     * @param manifestCodec manifest codec
     * @param integrityVerifier artifact metadata verifier
     * @param workDirectory private local directory for generated commit markers
     */
    public ReplayArtifactPublisher(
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

    public ReplayArtifactPublisher(
            ReplayStorage storage,
            ReplayManifestCodec manifestCodec,
            ArtifactIntegrityVerifier integrityVerifier,
            Path workDirectory,
            ReplayDiagnostics diagnostics) {
        this(storage, manifestCodec, integrityVerifier, workDirectory, diagnostics,
                Clock.systemUTC());
    }

    public ReplayArtifactPublisher(
            ReplayStorage storage,
            ReplayManifestCodec manifestCodec,
            ArtifactIntegrityVerifier integrityVerifier,
            Path workDirectory,
            ReplayDiagnostics diagnostics,
            Clock clock) {
        this.storage = Objects.requireNonNull(storage, "storage");
        this.manifestCodec = Objects.requireNonNull(manifestCodec, "manifestCodec");
        this.integrityVerifier = Objects.requireNonNull(integrityVerifier, "integrityVerifier");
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
     * @return the published manifest and its digest
     * @throws IOException when a file could not be read or the storage failed; the replay is not
     *     published then
     */
    public PublishedReplay publish(PublishRequest request) throws IOException {
        Objects.requireNonNull(request, "request");
        Path work = createWorkDirectory(request.replayId());
        try {
            return publishInto(work, request);
        } finally {
            deleteWorkDirectory(work);
        }
    }

    /**
     * A replay whose manifest is already published was committed by an earlier attempt whose caller
     * did not learn of it; it is not uploaded again. Whatever else an earlier attempt left behind is
     * removed first, so a retry starts from a clean staging area.
     */
    private PublishedReplay publishInto(Path work, PublishRequest request) throws IOException {
        List<ArtifactSpec> specs = artifactSpecs(request);
        if (storage.exists(request.replayId(), ArtifactKey.of(MANIFEST_PATH))) {
            List<ArtifactFile> files = new ArrayList<>();
            for (ArtifactSpec spec : specs) {
                files.add(describe(spec));
            }
            return writeManifest(work, request, files);
        }
        storage.delete(request.replayId());
        StagingReplay staging = storage.stage(request.replayId());
        // The files are read where the recording sealed them: they are written once and never
        // changed, and the integrity verifier refuses anything but a regular file.
        List<ArtifactFile> files = Parallel.map(specs, UPLOAD_PARALLELISM, spec -> {
            ArtifactFile file = describe(spec);
            measuredPut(staging, ArtifactKey.of(file.path()), spec.source());
            return file;
        });
        PublishedReplay published = writeManifest(work, request, files);
        measuredPut(staging, ArtifactKey.of(MANIFEST_PATH), work.resolve(MANIFEST_PATH));
        storage.publish(staging);
        return published;
    }

    private void measuredPut(StagingReplay staging, ArtifactKey key, Path source) throws IOException {
        diagnostics.measureStorage(Files.size(source), () -> {
            storage.put(staging, key, source);
            return null;
        });
    }

    private ArtifactFile describe(ArtifactSpec spec) throws IOException {
        return integrityVerifier.describe(spec.type(), spec.path(), spec.source(), spec.feature());
    }

    private PublishedReplay writeManifest(
            Path work,
            PublishRequest request,
            List<ArtifactFile> files) throws IOException {
        ReplayManifest manifest = ReplayManifest.of(
                request.replayId().toString(),
                request.adapterId(),
                request.protocolVersion(),
                request.registryFingerprint(),
                request.payloadVersion(),
                request.durationNanos(),
                request.barriers(),
                request.tracks().stream().map(TrackFiles::spec).toList(),
                files);
        Path target = work.resolve(MANIFEST_PATH);
        manifestCodec.write(target, manifest);
        return new PublishedReplay(manifest, integrityVerifier.sha256(target));
    }

    private Path createWorkDirectory(ReplayId replayId) throws IOException {
        Files.createDirectories(workDirectory);
        return Files.createTempDirectory(workDirectory, ".publish-" + replayId + "-");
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
}
