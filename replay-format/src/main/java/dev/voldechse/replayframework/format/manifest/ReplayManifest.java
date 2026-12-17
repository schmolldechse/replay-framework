package dev.voldechse.replayframework.format.manifest;

import dev.voldechse.replayframework.format.ReplayFeatures;
import dev.voldechse.replayframework.format.ReplayFormatVersions;
import dev.voldechse.replayframework.format.track.TrackDescriptor;
import dev.voldechse.replayframework.format.track.TrackKey;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.Collections;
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
 * @param tracks the tracks of the replay, ordered by ID
 * @param contributions the plugin contributions whose ID the frames of the
 *                      replay name as their source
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
        List<TrackDescriptor> tracks,
        List<ArtifactFile> files,
        List<Contribution> contributions) {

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
        tracks = validateTracks(tracks);
        Objects.requireNonNull(files, "files");
        Set<String> paths = new HashSet<>();
        Map<Integer, Integer> indexes = new HashMap<>();
        Set<Integer> trackIds = new HashSet<>();
        tracks.forEach(track -> trackIds.add(track.id()));
        for (ArtifactFile file : files) {
            Objects.requireNonNull(file, "files contains null");
            if (!paths.add(file.path())) {
                throw new IllegalArgumentException("duplicate manifest artifact path: " + file.path());
            }
            if (file.feature().isPresent()) {
                String feature = file.feature().get();
                if (!requiredFeatures.contains(feature) && !optionalFeatures.contains(feature)) {
                    throw new IllegalArgumentException(
                            "artifact belongs to an undeclared feature: " + file.path());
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
        for (TrackDescriptor track : tracks) {
            if (indexes.getOrDefault(track.id(), 0) != 1) {
                throw new IllegalArgumentException("track " + track.id() + " needs exactly one index");
            }
        }
        files = files.stream()
                .sorted(Comparator.comparing(ArtifactFile::path))
                .toList();
        contributions = List.copyOf(Objects.requireNonNull(contributions, "contributions"));
        Set<Integer> contributionIds = new HashSet<>();
        for (Contribution contribution : contributions) {
            if (!contributionIds.add(contribution.id())) {
                throw new IllegalArgumentException("duplicate contribution id: " + contribution.id());
            }
        }
    }

    /**
     * Creates a manifest of the current format without features.
     *
     * @param replayId canonical UUID string of the replay
     * @param adapterId adapter that produced the replay
     * @param protocolVersion Minecraft protocol version
     * @param registryFingerprint adapter registry fingerprint
     * @param payloadVersion how the adapter encoded checkpoints and packets
     * @param durationNanos replay duration in nanoseconds
     * @param tracks the tracks of the replay
     * @param files the files of the tracks
     * @return the manifest
     */
    public static ReplayManifest of(
            String replayId,
            String adapterId,
            int protocolVersion,
            String registryFingerprint,
            int payloadVersion,
            long durationNanos,
            List<TrackDescriptor> tracks,
            List<ArtifactFile> files) {
        return new ReplayManifest(
                ReplayFormatVersions.Artifact.MANIFEST.current(), Set.of(), Set.of(),
                replayId, adapterId, protocolVersion, registryFingerprint, payloadVersion,
                durationNanos, tracks, files, List.of());
    }

    /**
     * What one plugin added to a replay.
     *
     * @param id the source its frames name; from one up
     * @param key the plugin's key for it
     * @param plugin the name of the plugin
     * @param kind whether its frames are packets or data of the plugin's own
     * @param dataVersion the version of the plugin's data; zero for packets
     * @param scope how it was bound to the recording
     */
    public record Contribution(int id, String key, String plugin, Kind kind, int dataVersion, Scope scope) {

        /** What the frames of a contribution hold. */
        public enum Kind {
            /** Minecraft packets, played back like the framework's own. */
            PACKETS,
            /** Bytes of the plugin's own, which only the plugin reads. */
            DATA
        }

        /** How a contribution was bound to the recording. */
        public enum Scope {
            /** To the recording, in its global track. */
            RECORDING,
            /** To one world of the recording. */
            WORLD,
            /** To a position, in every recording that covered it. */
            SCENE
        }

        /** Validates the values. */
        public Contribution {
            if (id < 1) {
                throw new IllegalArgumentException("contribution id must be positive");
            }
            key = requireNonEmpty(key, "key");
            plugin = requireNonEmpty(plugin, "plugin");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(scope, "scope");
            if (dataVersion < 0) {
                throw new IllegalArgumentException("dataVersion must not be negative");
            }
        }
    }

    /** Returns a copy with an additional optional feature and its files. */
    public ReplayManifest withOptionalFeature(String feature, List<ArtifactFile> featureFiles) {
        ReplayFeatures.requireName(feature);
        Set<String> optional = new TreeSet<>(optionalFeatures);
        optional.add(feature);
        List<ArtifactFile> all = new ArrayList<>(files);
        all.addAll(Objects.requireNonNull(featureFiles, "featureFiles"));
        return new ReplayManifest(
                format, requiredFeatures, optional, replayId, adapterId, protocolVersion,
                registryFingerprint, payloadVersion, durationNanos, tracks, all, contributions);
    }

    /** Returns the files of one feature, ordered by path. */
    public List<ArtifactFile> featureFiles(String feature) {
        Objects.requireNonNull(feature, "feature");
        return files.stream().filter(file -> file.feature().equals(Optional.of(feature))).toList();
    }

    /** Returns the track with the given ID. */
    public Optional<TrackDescriptor> track(int id) {
        return tracks.stream().filter(track -> track.id() == id).findFirst();
    }

    /** Returns the files of one track, ordered by path. */
    public List<ArtifactFile> files(TrackDescriptor track) {
        Objects.requireNonNull(track, "track");
        return files.stream()
                .filter(file -> file.feature().isEmpty() && file.trackId() == track.id())
                .toList();
    }

    private static List<TrackDescriptor> validateTracks(List<TrackDescriptor> tracks) {
        Objects.requireNonNull(tracks, "tracks");
        Set<Integer> ids = new HashSet<>();
        Set<TrackKey> keys = new HashSet<>();
        for (TrackDescriptor track : tracks) {
            Objects.requireNonNull(track, "tracks contains null");
            if (!ids.add(track.id())) {
                throw new IllegalArgumentException("duplicate track id: " + track.id());
            }
            if (!keys.add(track.key())) {
                throw new IllegalArgumentException("duplicate track: " + track.key());
            }
        }
        return tracks.stream().sorted(Comparator.comparingInt(TrackDescriptor::id)).toList();
    }

    /** Artifact categories addressable by the manifest. */
    public enum ArtifactType {
        /** Uncompressed binary seek index. */
        INDEX,
        /** Compressed packet segment. */
        SEGMENT,
        /** Compressed checkpoint packet bundle. */
        CHECKPOINT,
        /** A file of a feature, outside the track directories. */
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

        /** Creates a file of a feature. */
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
                if (path.startsWith(TRACKS) || path.equals(MANIFEST)) {
                    throw new IllegalArgumentException(
                            "a feature file must lie outside the track directories: " + path);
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
