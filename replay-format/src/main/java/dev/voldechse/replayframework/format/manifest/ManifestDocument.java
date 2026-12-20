package dev.voldechse.replayframework.format.manifest;

import dev.voldechse.replayframework.api.document.codec.reflect.DocumentNullable;
import dev.voldechse.replayframework.format.CorruptReplayArtifactException;
import dev.voldechse.replayframework.format.track.BlockStateTrack;
import dev.voldechse.replayframework.format.track.GlobalTrack;
import dev.voldechse.replayframework.format.track.SubjectSpec;
import dev.voldechse.replayframework.format.track.SubjectStateTrack;
import dev.voldechse.replayframework.format.track.TrackId;
import dev.voldechse.replayframework.format.track.TrackSpec;
import dev.voldechse.replayframework.format.track.TrackSubject;
import dev.voldechse.replayframework.format.track.TrackTypeId;
import dev.voldechse.replayframework.format.track.WorldDimension;
import dev.voldechse.replayframework.format.track.WorldTrack;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;

import static dev.voldechse.replayframework.format.internal.Json.required;

/**
 * The JSON layout of {@code manifest.json}. Field order is the order in the
 * file; {@code null} fields are left out. Mapping to and from
 * {@link ReplayManifest} lives here, so the manifest itself knows nothing of
 * JSON.
 *
 * <p>Every track carries a namespaced {@code type} and only the fields that
 * type defines: worlds have a dimension, subject tracks have a subject and
 * presence, block state tracks have a world. Absent fields are {@code null}
 * while reading so that validation can report which field is missing.</p>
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
        List<Barrier> barriers,
        List<Track> tracks,
        List<File> files) {

    private static final String WHAT = "manifest";
    private static final String PLAYER = "player";
    private static final String ENTITY = "entity";

    /** One barrier of the shared barrier timeline. Its ordinal is its position in the list. */
    record Barrier(@DocumentNullable Long elapsedNanos) {

        static Barrier of(dev.voldechse.replayframework.format.index.BarrierTimeline.Barrier barrier) {
            return new Barrier(barrier.elapsedNanos());
        }
    }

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

    /** A stretch of time in which a subject was part of the recording; no {@code untilNanos} means to the end. */
    record Presence(@DocumentNullable Long fromNanos, @DocumentNullable Long untilNanos) {

        static Presence of(dev.voldechse.replayframework.format.track.Presence presence) {
            return new Presence(
                    presence.fromNanos(),
                    presence.untilNanos().isPresent() ? presence.untilNanos().getAsLong() : null);
        }

        dev.voldechse.replayframework.format.track.Presence toPresence(String what)
                throws CorruptReplayArtifactException {
            return new dev.voldechse.replayframework.format.track.Presence(
                    required(fromNanos, what, "presence fromNanos"),
                    untilNanos == null ? OptionalLong.empty() : OptionalLong.of(untilNanos));
        }
    }

    /**
     * The subject metadata of a subject state track. A player has a name; an
     * entity has an entity type and may have a custom name.
     */
    record Subject(
            @DocumentNullable String kind,
            @DocumentNullable String id,
            @DocumentNullable String type,
            @DocumentNullable String name) {

        static Subject of(SubjectSpec subject) {
            return switch (subject) {
                case SubjectSpec.Player player -> new Subject(
                        PLAYER, player.id().id().toString(), null, player.name());
                case SubjectSpec.Entity entity -> new Subject(
                        ENTITY, entity.id().id().toString(), entity.type(), entity.name());
            };
        }

        SubjectSpec toSpec(String what) throws CorruptReplayArtifactException {
            String subjectKind = required(kind, what, "subject kind");
            UUID subjectId = canonicalUuid(required(id, what, "subject id"));
            String displayName = name == null ? "" : name;
            try {
                return switch (subjectKind) {
                    case PLAYER -> {
                        if (type != null) {
                            throw new IllegalArgumentException("a player subject has no entity type");
                        }
                        yield SubjectSpec.player(TrackSubject.player(subjectId), displayName);
                    }
                    case ENTITY -> SubjectSpec.entity(
                            TrackSubject.entity(subjectId),
                            required(type, what, "subject entity type"),
                            displayName);
                    default -> throw new IllegalArgumentException(
                            "unknown subject kind: " + subjectKind);
                };
            } catch (IllegalArgumentException exception) {
                throw new CorruptReplayArtifactException(what + " subject values are invalid", exception);
            }
        }
    }

    /**
     * One track record. The namespaced {@code type} selects which of the
     * optional fields are valid; validation happens in {@link #toSpec(String)}.
     */
    record Track(
            @DocumentNullable Integer id,
            @DocumentNullable String type,
            @DocumentNullable String world,
            @DocumentNullable Dimension dimension,
            @DocumentNullable Subject subject,
            @DocumentNullable List<Presence> presence) {

        static Track of(TrackSpec track) {
            return switch (track) {
                case GlobalTrack global -> new Track(
                        global.id().value(), global.type().value(), null, null, null, null);
                case WorldTrack world -> new Track(
                        world.id().value(), world.type().value(), world.world(),
                        Dimension.of(world.dimension()), null, null);
                case SubjectStateTrack subject -> new Track(
                        subject.id().value(), subject.type().value(), null, null,
                        Subject.of(subject.subject()),
                        subject.presence().stream().map(Presence::of).toList());
                case BlockStateTrack block -> new Track(
                        block.id().value(), block.type().value(), block.world(), null, null, null);
            };
        }

        TrackSpec toSpec(String what) throws CorruptReplayArtifactException {
            Integer trackId = required(id, what, "id");
            String trackType = required(type, what, "type");
            try {
                TrackTypeId typeId = new TrackTypeId(trackType);
                boolean hasPresence = presence != null && !presence.isEmpty();
                if (typeId.equals(TrackTypeId.GLOBAL)) {
                    requireAbsent(world, dimension, subject, hasPresence ? presence : null, what, "global");
                    return new GlobalTrack(new TrackId(trackId));
                }
                if (typeId.equals(TrackTypeId.WORLD)) {
                    requireAbsent(subject, hasPresence ? presence : null, what, "world");
                    if (dimension == null) {
                        throw new IllegalArgumentException("a world track needs a dimension");
                    }
                    return new WorldTrack(
                            new TrackId(trackId),
                            required(world, what, "world"),
                            dimension.toDimension(what));
                }
                if (typeId.equals(TrackTypeId.SUBJECT_STATE)) {
                    requireAbsent(world, dimension, what, "subject state");
                    if (subject == null) {
                        throw new IllegalArgumentException("a subject state track needs a subject");
                    }
                    List<dev.voldechse.replayframework.format.track.Presence> intervals = new ArrayList<>();
                    for (Presence interval : presence == null ? List.<Presence>of() : presence) {
                        intervals.add(required(interval, what, "presence").toPresence(what));
                    }
                    return new SubjectStateTrack(new TrackId(trackId), subject.toSpec(what), intervals);
                }
                if (typeId.equals(TrackTypeId.BLOCK_STATE)) {
                    requireAbsent(dimension, subject, hasPresence ? presence : null, what, "block state");
                    return new BlockStateTrack(
                            new TrackId(trackId),
                            required(world, what, "world"));
                }
                throw new IllegalArgumentException("unknown track type: " + trackType);
            } catch (IllegalArgumentException | NullPointerException exception) {
                throw new CorruptReplayArtifactException(what + " values are invalid", exception);
            }
        }

        private static void requireAbsent(
                Object a, Object b, String what, String trackName) {
            if (a != null || b != null) {
                throw new IllegalArgumentException("a " + trackName + " track has unexpected fields");
            }
        }

        private static void requireAbsent(
                Object a, Object b, Object c, Object d, String what, String trackName) {
            if (a != null || b != null || c != null || d != null) {
                throw new IllegalArgumentException("a " + trackName + " track has unexpected fields");
            }
        }

        private static void requireAbsent(
                Object a, Object b, Object c, String what, String trackName) {
            if (a != null || b != null || c != null) {
                throw new IllegalArgumentException("a " + trackName + " track has unexpected fields");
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

        ReplayManifest.ArtifactFile toArtifactFile(String what) throws CorruptReplayArtifactException {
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
                manifest.barriers().barriers().stream().map(Barrier::of).toList(),
                manifest.tracks().stream().map(Track::of).toList(),
                manifest.files().stream().map(File::of).toList());
    }

    ReplayManifest toManifest() throws CorruptReplayArtifactException {
        List<TrackSpec> trackDescriptors = new ArrayList<>();
        for (Track track : required(tracks, WHAT, "tracks")) {
            trackDescriptors.add(required(track, WHAT, "track").toSpec(WHAT + " track"));
        }
        List<ReplayManifest.ArtifactFile> artifactFiles = new ArrayList<>();
        for (File file : required(files, WHAT, "files")) {
            artifactFiles.add(required(file, WHAT, "file").toArtifactFile(WHAT + " file"));
        }
        List<dev.voldechse.replayframework.format.index.BarrierTimeline.Barrier> timeline =
                new ArrayList<>();
        List<Barrier> encodedBarriers = required(barriers, WHAT, "barriers");
        for (int ordinal = 0; ordinal < encodedBarriers.size(); ordinal++) {
            Barrier barrier = required(encodedBarriers.get(ordinal), WHAT, "barrier");
            timeline.add(new dev.voldechse.replayframework.format.index.BarrierTimeline.Barrier(
                    ordinal, required(barrier.elapsedNanos, WHAT, "barrier elapsedNanos")));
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
                    dev.voldechse.replayframework.format.index.BarrierTimeline.ofBarriers(timeline),
                    trackDescriptors,
                    artifactFiles);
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
