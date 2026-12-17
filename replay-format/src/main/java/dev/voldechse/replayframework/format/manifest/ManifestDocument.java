package dev.voldechse.replayframework.format.manifest;

import dev.voldechse.replayframework.api.document.codec.reflect.DocumentNullable;
import dev.voldechse.replayframework.format.CorruptReplayArtifactException;
import dev.voldechse.replayframework.format.track.TrackDescriptor;
import dev.voldechse.replayframework.format.track.TrackKind;
import dev.voldechse.replayframework.format.track.TrackSubject;
import dev.voldechse.replayframework.format.track.WorldDimension;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static dev.voldechse.replayframework.format.internal.Json.required;

/**
 * The JSON layout of {@code manifest.json}. Field order is the order in
 * the file; {@code null} fields are left out. Mapping to and from
 * {@link ReplayManifest} lives here, so the manifest itself knows nothing
 * of JSON.
 *
 * <p>Every scalar field reads an absent value as {@code null}, so that
 * {@link #toManifest()} reports which field is missing; the codec requires
 * the lists.</p>
 */
record ManifestDocument(
        @DocumentNullable Integer format,
        List<String> requiredFeatures,
        List<String> optionalFeatures,
        @DocumentNullable String replayId,
        @DocumentNullable String adapterId,
        @DocumentNullable Integer protocolVersion,
        @DocumentNullable String registryFingerprint,
        @DocumentNullable Integer payloadVersion,
        @DocumentNullable Long durationNanos,
        List<Track> tracks,
        List<File> files,
        List<Contribution> contributions) {

    private static final String WHAT = "manifest";

    /** The dimension of a world track's world. */
    record Dimension(@DocumentNullable String type, @DocumentNullable Integer minY,
            @DocumentNullable Integer height) {

        static Dimension of(WorldDimension dimension) {
            return new Dimension(dimension.type(), dimension.minY(), dimension.height());
        }

        WorldDimension toDimension(String what) throws CorruptReplayArtifactException {
            return new WorldDimension(
                    required(type, what, "dimension type"),
                    required(minY, what, "dimension minY"),
                    required(height, what, "dimension height"));
        }
    }

    /** One track. Subject kind and ID are present together or not at all. */
    record Contribution(@DocumentNullable Integer id, @DocumentNullable String key,
            @DocumentNullable String plugin, @DocumentNullable String kind,
            @DocumentNullable Integer dataVersion, @DocumentNullable String scope) {

        static Contribution of(ReplayManifest.Contribution contribution) {
            return new Contribution(
                    contribution.id(), contribution.key(), contribution.plugin(), contribution.kind().name(),
                    contribution.dataVersion(), contribution.scope().name());
        }

        ReplayManifest.Contribution toContribution() throws CorruptReplayArtifactException {
            String what = WHAT + " contribution";
            try {
                return new ReplayManifest.Contribution(
                        required(id, what, "id"),
                        required(key, what, "key"),
                        required(plugin, what, "plugin"),
                        ReplayManifest.Contribution.Kind.valueOf(required(kind, what, "kind")),
                        required(dataVersion, what, "dataVersion"),
                        ReplayManifest.Contribution.Scope.valueOf(required(scope, what, "scope")));
            } catch (IllegalArgumentException | NullPointerException exception) {
                throw new CorruptReplayArtifactException(what + " values are invalid", exception);
            }
        }
    }

    record Track(@DocumentNullable Integer id, @DocumentNullable String kind, @DocumentNullable String world,
            @DocumentNullable String subjectKind, @DocumentNullable String subjectId, @DocumentNullable String label,
            @DocumentNullable String type, @DocumentNullable Dimension dimension) {

        static Track of(TrackDescriptor track) {
            return new Track(
                    track.id(),
                    track.kind().name(),
                    track.world().orElse(null),
                    track.subject().map(subject -> subject.kind().name()).orElse(null),
                    track.subject().map(subject -> subject.id().toString()).orElse(null),
                    track.label(),
                    track.type().orElse(null),
                    track.dimension().map(Dimension::of).orElse(null));
        }

        TrackDescriptor toDescriptor() throws CorruptReplayArtifactException {
            String what = WHAT + " track";
            Integer trackId = required(id, what, "id");
            String trackKind = required(kind, what, "kind");
            String trackLabel = required(label, what, "label");
            if ((subjectKind == null) != (subjectId == null)) {
                throw new CorruptReplayArtifactException(what + " needs both subjectKind and subjectId");
            }
            try {
                Optional<TrackSubject> subject = subjectKind == null
                        ? Optional.empty()
                        : Optional.of(new TrackSubject(
                                TrackSubject.Kind.valueOf(subjectKind), canonicalUuid(subjectId)));
                return new TrackDescriptor(
                        trackId, TrackKind.valueOf(trackKind), Optional.ofNullable(world), subject, trackLabel,
                        Optional.ofNullable(type),
                        dimension == null ? Optional.empty() : Optional.of(dimension.toDimension(what)));
            } catch (IllegalArgumentException | NullPointerException exception) {
                throw new CorruptReplayArtifactException(what + " values are invalid", exception);
            }
        }
    }

    /** One artifact file; {@code feature} is set exactly for feature files. */
    record File(@DocumentNullable String type, @DocumentNullable String path, @DocumentNullable Long sizeBytes,
            @DocumentNullable String sha256, @DocumentNullable String feature) {

        static File of(ReplayManifest.ArtifactFile file) {
            return new File(
                    file.type().name(), file.path(), file.sizeBytes(), file.sha256(), file.feature().orElse(null));
        }

        ReplayManifest.ArtifactFile toArtifactFile() throws CorruptReplayArtifactException {
            String what = WHAT + " file";
            try {
                return new ReplayManifest.ArtifactFile(
                        ReplayManifest.ArtifactType.valueOf(required(type, what, "type")),
                        required(path, what, "path"),
                        required(sizeBytes, what, "sizeBytes"),
                        required(sha256, what, "sha256"),
                        Optional.ofNullable(feature));
            } catch (IllegalArgumentException | NullPointerException exception) {
                throw new CorruptReplayArtifactException(what + " values are invalid", exception);
            }
        }
    }

    static ManifestDocument of(ReplayManifest manifest) {
        return new ManifestDocument(
                manifest.format(),
                List.copyOf(manifest.requiredFeatures()),
                List.copyOf(manifest.optionalFeatures()),
                manifest.replayId(),
                manifest.adapterId(),
                manifest.protocolVersion(),
                manifest.registryFingerprint(),
                manifest.payloadVersion(),
                manifest.durationNanos(),
                manifest.tracks().stream().map(Track::of).toList(),
                manifest.files().stream().map(File::of).toList(),
                manifest.contributions().stream().map(Contribution::of).toList());
    }

    ReplayManifest toManifest() throws CorruptReplayArtifactException {
        List<TrackDescriptor> trackDescriptors = new ArrayList<>();
        for (Track track : required(tracks, WHAT, "tracks")) {
            trackDescriptors.add(required(track, WHAT, "track").toDescriptor());
        }
        List<ReplayManifest.ArtifactFile> artifactFiles = new ArrayList<>();
        for (File file : required(files, WHAT, "files")) {
            artifactFiles.add(required(file, WHAT, "file").toArtifactFile());
        }
        List<ReplayManifest.Contribution> contributed = new ArrayList<>();
        for (Contribution contribution : required(contributions, WHAT, "contributions")) {
            contributed.add(required(contribution, WHAT, "contribution").toContribution());
        }
        try {
            return new ReplayManifest(
                    required(format, WHAT, "format"),
                    features(required(requiredFeatures, WHAT, "requiredFeatures"), "requiredFeatures"),
                    features(required(optionalFeatures, WHAT, "optionalFeatures"), "optionalFeatures"),
                    required(replayId, WHAT, "replayId"),
                    required(adapterId, WHAT, "adapterId"),
                    required(protocolVersion, WHAT, "protocolVersion"),
                    required(registryFingerprint, WHAT, "registryFingerprint"),
                    required(payloadVersion, WHAT, "payloadVersion"),
                    required(durationNanos, WHAT, "durationNanos"),
                    trackDescriptors,
                    artifactFiles,
                    contributed);
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new CorruptReplayArtifactException(WHAT + " values are invalid", exception);
        }
    }

    private static Set<String> features(List<String> names, String field) throws CorruptReplayArtifactException {
        Set<String> features = new HashSet<>();
        for (String name : names) {
            if (!features.add(required(name, WHAT, field + " entry"))) {
                throw new CorruptReplayArtifactException("duplicate feature in " + field + ": " + name);
            }
        }
        return features;
    }

    private static UUID canonicalUuid(String value) {
        UUID uuid = UUID.fromString(value);
        if (!uuid.toString().equals(value)) {
            throw new IllegalArgumentException("subject id must be a canonical UUID string");
        }
        return uuid;
    }
}
