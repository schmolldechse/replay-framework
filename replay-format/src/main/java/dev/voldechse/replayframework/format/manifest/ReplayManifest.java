package dev.voldechse.replayframework.format.manifest;

import dev.voldechse.replayframework.format.ReplayFeatures;
import dev.voldechse.replayframework.format.ReplayFormatVersions;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import dev.voldechse.replayframework.format.track.TrackKey;
import dev.voldechse.replayframework.format.track.TrackSpec;
import dev.voldechse.replayframework.format.track.type.GlobalTrack;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Immutable replay commit metadata and its published artifact inventory.
 *
 * <p>See {@code docs/format-versioning.md} for how the fields evolve.</p>
 *
 * @param format container format version of the manifest
 * @param requiredFeatures features a reader must know to play the replay
 * @param optionalFeatures features a reader may ignore
 * @param replayId canonical UUID string of the replay
 * @param adapterId adapter that produced the replay
 * @param protocolVersion Minecraft protocol version
 * @param registryFingerprint adapter registry fingerprint
 * @param payloadVersion how the adapter encoded checkpoints and packets
 * @param durationNanos replay duration in nanoseconds
 * @param barriers the checkpoint barriers every track shares; the first one is at the start
 * @param tracks the tracks of the replay, ordered by ID; exactly one is the {@link GlobalTrack}
 * @param files published replay artifacts: the files of the tracks and of features
 */
public record ReplayManifest(
        int format,
        Set<String> requiredFeatures,
        Set<String> optionalFeatures,
        String replayId,
        String adapterId,
        int protocolVersion,
        String registryFingerprint,
        int payloadVersion,
        long durationNanos,
        BarrierTimeline barriers,
        List<TrackSpec> tracks,
        List<ArtifactFile> files) {

    /** Validates and canonicalizes the replay manifest. */
    public ReplayManifest {
        if (format < 1) {
            throw new IllegalArgumentException("format must be positive");
        }
        requiredFeatures = features(requiredFeatures, "requiredFeatures");
        optionalFeatures = features(optionalFeatures, "optionalFeatures");
        for (String feature : requiredFeatures) {
            if (optionalFeatures.contains(feature)) {
                throw new IllegalArgumentException("feature is both required and optional: " + feature);
            }
        }
        replayId = canonicalUuid(replayId);
        adapterId = requireNonEmpty(adapterId, "adapterId");
        if (protocolVersion < 0) {
            throw new IllegalArgumentException("protocolVersion must not be negative");
        }
        registryFingerprint = requireNonEmpty(registryFingerprint, "registryFingerprint");
        if (payloadVersion < 0) {
            throw new IllegalArgumentException("payloadVersion must not be negative");
        }
        if (durationNanos < 0L) {
            throw new IllegalArgumentException("durationNanos must not be negative");
        }
        validateBarriers(barriers, durationNanos);
        tracks = validateTracks(tracks);
        for (TrackSpec track : tracks) {
            Optional<String> feature = track.type().feature();
            if (feature.isPresent() && !declared(feature.get(), requiredFeatures, optionalFeatures)) {
                throw new IllegalArgumentException("track belongs to an undeclared feature: " + track.key());
            }
        }
        Objects.requireNonNull(files, "files");
        Set<String> paths = new HashSet<>();
        Map<Integer, Integer> indexes = new HashMap<>();
        Set<Integer> trackIds = new HashSet<>();
        tracks.forEach(track -> trackIds.add(track.id().value()));
        for (ArtifactFile file : files) {
            Objects.requireNonNull(file, "files contains null");
            if (!paths.add(file.path())) {
                throw new IllegalArgumentException("duplicate manifest artifact path: " + file.path());
            }
            if (file.feature().isPresent()) {
                if (!declared(file.feature().get(), requiredFeatures, optionalFeatures)) {
                    throw new IllegalArgumentException(
                            "artifact belongs to an undeclared feature: " + file.path());
                }
                if (tracks.stream().anyMatch(track -> file.path().startsWith(track.directory() + "/"))) {
                    throw new IllegalArgumentException(
                            "a feature file must lie outside the track directories: " + file.path());
                }
                continue;
            }
            if (!trackIds.contains(file.trackId())) {
                throw new IllegalArgumentException("artifact belongs to no track: " + file.path());
            }
            if (file.type() == ArtifactType.INDEX) {
                indexes.merge(file.trackId(), 1, Integer::sum);
            }
        }
        for (TrackSpec track : tracks) {
            if (indexes.getOrDefault(track.id().value(), 0) != 1) {
                throw new IllegalArgumentException("track " + track.id().value() + " needs exactly one index");
            }
        }
        files = files.stream()
                .sorted(Comparator.comparing(ArtifactFile::path))
                .toList();
    }

    /**
     * Creates a manifest of the current format. Its features are those its
     * tracks and files belong to, all of them optional.
     *
     * @param replayId canonical UUID string of the replay
     * @param adapterId adapter that produced the replay
     * @param protocolVersion Minecraft protocol version
     * @param registryFingerprint adapter registry fingerprint
     * @param payloadVersion how the adapter encoded checkpoints and packets
     * @param durationNanos replay duration in nanoseconds
     * @param barriers the checkpoint barriers
     * @param tracks the tracks of the replay
     * @param files the files of the tracks and of features
     * @return the manifest
     */
    public static ReplayManifest of(
            String replayId,
            String adapterId,
            int protocolVersion,
            String registryFingerprint,
            int payloadVersion,
            long durationNanos,
            BarrierTimeline barriers,
            List<TrackSpec> tracks,
            List<ArtifactFile> files) {
        Set<String> features = new TreeSet<>();
        tracks.forEach(track -> track.type().feature().ifPresent(features::add));
        files.forEach(file -> file.feature().ifPresent(features::add));
        return new ReplayManifest(
                ReplayFormatVersions.Artifact.MANIFEST.current(), Set.of(), features,
                replayId, adapterId, protocolVersion, registryFingerprint, payloadVersion,
                durationNanos, barriers, tracks, files);
    }

    /** Returns the files of one feature, ordered by path. */
    public List<ArtifactFile> featureFiles(String feature) {
        Objects.requireNonNull(feature, "feature");
        return files.stream().filter(file -> file.feature().equals(Optional.of(feature))).toList();
    }

    /** Returns the track with the given ID. */
    public Optional<TrackSpec> track(int id) {
        return tracks.stream().filter(track -> track.id().value() == id).findFirst();
    }

    /** Returns the files of one track, ordered by path. */
    public List<ArtifactFile> files(TrackSpec track) {
        Objects.requireNonNull(track, "track");
        return files.stream()
                .filter(file -> file.feature().isEmpty() && file.trackId() == track.id().value())
                .toList();
    }

    private static boolean declared(String feature, Set<String> required, Set<String> optional) {
        return required.contains(feature) || optional.contains(feature);
    }

    private static void validateBarriers(BarrierTimeline barriers, long durationNanos) {
        if (Objects.requireNonNull(barriers, "barriers").isEmpty() || barriers.elapsedNanos(0) != 0L) {
            throw new IllegalArgumentException("a replay needs a barrier at its start");
        }
        if (barriers.elapsedNanos(barriers.size() - 1) > durationNanos) {
            throw new IllegalArgumentException("a barrier lies after the end of the replay");
        }
    }

    private static List<TrackSpec> validateTracks(List<TrackSpec> tracks) {
        Objects.requireNonNull(tracks, "tracks");
        Set<Integer> ids = new HashSet<>();
        Set<TrackKey> keys = new HashSet<>();
        for (TrackSpec track : tracks) {
            Objects.requireNonNull(track, "tracks contains null");
            if (!ids.add(track.id().value())) {
                throw new IllegalArgumentException("duplicate track id: " + track.id().value());
            }
            if (!keys.add(track.key())) {
                throw new IllegalArgumentException("duplicate track: " + track.key());
            }
        }
        if (!keys.contains(GlobalTrack.KEY)) {
            throw new IllegalArgumentException("a replay needs a global track");
        }
        return tracks.stream().sorted(Comparator.comparingInt(track -> track.id().value())).toList();
    }

    /** Artifact categories addressable by the manifest. */
    public enum ArtifactType {
        /** Uncompressed binary seek index. */
        INDEX,
        /** Compressed packet segment. */
        SEGMENT,
        /** Compressed checkpoint packet bundle. */
        CHECKPOINT,
        /** A file of a feature, also a file of a track whose feature the reader does not know. */
        FEATURE
    }

    /**
     * Immutable file metadata and integrity value.
     *
     * @param type artifact category
     * @param path canonical relative artifact path
     * @param sizeBytes exact stored byte size
     * @param sha256 lowercase SHA-256 digest of the stored bytes
     * @param feature the feature the file belongs to; empty for the files of a track
     */
    public record ArtifactFile(
            ArtifactType type,
            String path,
            long sizeBytes,
            String sha256,
            Optional<String> feature) {

        /** Validates artifact path and digest invariants. */
        public ArtifactFile {
            Objects.requireNonNull(type, "type");
            path = canonicalPath(path);
            if (sizeBytes < 0L) {
                throw new IllegalArgumentException("sizeBytes must not be negative");
            }
            Objects.requireNonNull(sha256, "sha256");
            if (!sha256.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException("sha256 must contain 64 lowercase hex characters");
            }
            Objects.requireNonNull(feature, "feature");
            feature.ifPresent(ReplayFeatures::requireName);
            if ((type == ArtifactType.FEATURE) != feature.isPresent()) {
                throw new IllegalArgumentException("exactly the FEATURE artifacts name a feature: " + path);
            }
            validateTypePath(type, path);
        }

        /** Creates the file of a track. */
        public ArtifactFile(ArtifactType type, String path, long sizeBytes, String sha256) {
            this(type, path, sizeBytes, sha256, Optional.empty());
        }

        /** Creates the file of a feature. */
        public static ArtifactFile ofFeature(String feature, String path, long sizeBytes, String sha256) {
            return new ArtifactFile(ArtifactType.FEATURE, path, sizeBytes, sha256, Optional.of(feature));
        }

        /**
         * The ID of the track the file belongs to: {@code tracks/<id>/...}.
         *
         * @throws IllegalStateException for the file of a feature
         */
        public int trackId() {
            if (feature.isPresent()) {
                throw new IllegalStateException("a feature file belongs to no track: " + path);
            }
            return trackIdOf(path);
        }

        /** The path of the file inside its track directory. */
        public String trackPath() {
            trackId();
            return path.substring(path.indexOf('/', TRACKS.length()) + 1);
        }

        private static final String TRACKS = "tracks/";
        private static final String MANIFEST = "manifest.json";

        private static int trackIdOf(String path) {
            int end = path.indexOf('/', TRACKS.length());
            if (!path.startsWith(TRACKS) || end < 0) {
                throw new IllegalArgumentException("artifact path is not inside a track: " + path);
            }
            String id = path.substring(TRACKS.length(), end);
            if (!id.matches("0|[1-9][0-9]{0,8}")) {
                throw new IllegalArgumentException("artifact path has an invalid track id: " + path);
            }
            return Integer.parseInt(id);
        }

        private static void validateTypePath(ArtifactType type, String path) {
            if (type == ArtifactType.FEATURE) {
                if (path.equals(MANIFEST)) {
                    throw new IllegalArgumentException("the manifest does not list itself");
                }
                return;
            }
            trackIdOf(path);
            String local = path.substring(path.indexOf('/', TRACKS.length()) + 1);
            boolean valid = switch (type) {
                case INDEX -> local.equals("index.bin");
                case SEGMENT -> local.startsWith("segments/") && local.endsWith(".segment")
                        && local.length() > "segments/.segment".length()
                        && local.indexOf('/', "segments/".length()) < 0;
                case CHECKPOINT -> local.startsWith("checkpoints/") && local.endsWith(".checkpoint")
                        && local.length() > "checkpoints/.checkpoint".length()
                        && local.indexOf('/', "checkpoints/".length()) < 0;
                case FEATURE -> throw new AssertionError("handled above");
            };
            if (!valid) {
                throw new IllegalArgumentException(
                        "artifact path does not match its type: " + type + " / " + path);
            }
        }
    }

    private static Set<String> features(Set<String> features, String field) {
        Objects.requireNonNull(features, field);
        Set<String> sorted = new TreeSet<>();
        for (String feature : features) {
            sorted.add(ReplayFeatures.requireName(feature));
        }
        return Collections.unmodifiableSet(sorted);
    }

    private static String canonicalUuid(String value) {
        Objects.requireNonNull(value, "replayId");
        try {
            UUID uuid = UUID.fromString(value);
            String canonical = uuid.toString();
            if (!canonical.equals(value)) {
                throw new IllegalArgumentException("replayId must be a canonical UUID string");
            }
            return canonical;
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("replayId must be a canonical UUID string", exception);
        }
    }

    private static String requireNonEmpty(String value, String field) {
        Objects.requireNonNull(value, field);
        if (value.isEmpty()) {
            throw new IllegalArgumentException(field + " must not be empty");
        }
        return value;
    }

    private static String canonicalPath(String value) {
        Objects.requireNonNull(value, "path");
        if (value.isEmpty() || value.startsWith("/") || value.startsWith("\\")
                || value.contains("\\")) {
            throw new IllegalArgumentException("artifact path must be relative and use '/' separators");
        }
        String[] segments = value.split("/", -1);
        for (String segment : segments) {
            if (segment.isEmpty() || segment.equals(".") || segment.equals("..")) {
                throw new IllegalArgumentException("artifact path contains an invalid segment: " + value);
            }
        }
        String canonical = String.join("/", segments);
        if (!canonical.equals(value)) {
            throw new IllegalArgumentException("artifact path is not canonical: " + value);
        }
        return canonical;
    }
}
