package dev.voldechse.replayframework.format.manifest;

import static dev.voldechse.replayframework.format.internal.Json.required;

import dev.voldechse.replayframework.api.document.Field;
import dev.voldechse.replayframework.api.document.codec.Codecs;
import dev.voldechse.replayframework.api.document.codec.reflect.DocumentNullable;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.node.Node;
import dev.voldechse.replayframework.format.CorruptReplayArtifactException;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import dev.voldechse.replayframework.format.internal.Json;
import dev.voldechse.replayframework.format.track.TrackId;
import dev.voldechse.replayframework.format.track.TrackSpec;
import dev.voldechse.replayframework.format.track.TrackType;
import dev.voldechse.replayframework.format.track.type.TrackTypes;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The JSON layout of {@code manifest.json}. Field order is the order in the
 * file; {@code null} fields are left out. Mapping to and from
 * {@link ReplayManifest} lives here, so the manifest itself knows nothing of
 * JSON.
 *
 * <p>A track is an object. Its {@code type} names a {@link TrackType}, its
 * {@code feature} the optional feature the type belongs to, if any; every
 * other field is the type's own.</p>
 */
record ManifestDocument(
        @DocumentNullable Integer format,
        List<String> requiredFeatures,
        List<String> optionalFeatures,
        @DocumentNullable String replayId,
        @DocumentNullable String adapterId,
        @DocumentNullable Integer protocolVersion,
        @DocumentNullable Numbers numbers,
        @DocumentNullable Integer payloadVersion,
        @DocumentNullable Long durationNanos,
        List<Barrier> barriers,
        List<Document> tracks,
        List<File> files) {

    private static final String WHAT = "manifest";
    private static final Field<String> TYPE = Codecs.STRING.field("type");
    private static final Field<String> FEATURE = Codecs.STRING.field("feature");
    private static final Field<TrackId> ID = TrackId.CODEC.field("id");

    /** The names behind the numbers in the packets, in number order. */
    record Numbers(List<String> packets, Map<String, List<String>> registries) {
    }

    /** One barrier of the shared barrier timeline. Its ordinal is its position in the list. */
    record Barrier(@DocumentNullable Long elapsedNanos) {
    }

    /** One artifact file; {@code feature} is set exactly for feature files. */
    record File(@DocumentNullable String type, @DocumentNullable String path, @DocumentNullable Long sizeBytes,
            @DocumentNullable String sha256, @DocumentNullable String feature) {

        static File of(ReplayManifest.ArtifactFile file) {
            return new File(
                    file.type().name(), file.path(), file.sizeBytes(), file.sha256(), file.feature().orElse(null));
        }

        ReplayManifest.ArtifactFile toArtifactFile(Ignored ignored) throws CorruptReplayArtifactException {
            String what = WHAT + " file";
            try {
                String canonical = required(path, what, "path");
                ReplayManifest.ArtifactType artifact =
                        ReplayManifest.ArtifactType.valueOf(required(type, what, "type"));
                Optional<String> owner = ignored.featureOf(canonical);
                return new ReplayManifest.ArtifactFile(
                        owner.isPresent() ? ReplayManifest.ArtifactType.FEATURE : artifact,
                        canonical,
                        required(sizeBytes, what, "sizeBytes"),
                        required(sha256, what, "sha256"),
                        owner.or(() -> Optional.ofNullable(feature)));
            } catch (IllegalArgumentException | NullPointerException exception) {
                throw new CorruptReplayArtifactException(what + " values are invalid", exception);
            }
        }
    }

    /**
     * The tracks of optional features the reader does not know. Their files
     * stay files of that feature, so they are still verified and listed.
     */
    private record Ignored(Map<String, String> featureByDirectory) {

        Optional<String> featureOf(String path) {
            return featureByDirectory.entrySet().stream()
                    .filter(track -> path.startsWith(track.getKey() + "/"))
                    .map(Map.Entry::getValue)
                    .findFirst();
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
                new Numbers(manifest.numbers().packets(), manifest.numbers().registries()),
                manifest.payloadVersion(),
                manifest.durationNanos(),
                manifest.barriers().barriers().stream()
                        .map(barrier -> new Barrier(barrier.elapsedNanos()))
                        .toList(),
                manifest.tracks().stream().map(track -> encode(track.type(), track)).toList(),
                manifest.files().stream().map(File::of).toList());
    }

    private static <T extends TrackSpec> Document encode(TrackType<T> type, TrackSpec track) {
        Document.Builder document = Document.builder().put(TYPE, type.id());
        type.feature().ifPresent(feature -> document.put(FEATURE, feature));
        Node fields = type.fields().encode(type.spec().cast(track));
        return document.putAll(Codecs.DOCUMENT.decode(fields)).build();
    }

    /** @param types the track types the reader knows */
    ReplayManifest toManifest(TrackTypes types) throws CorruptReplayArtifactException {
        Set<String> required = features(required(requiredFeatures, WHAT, "requiredFeatures"), "requiredFeatures");
        Set<String> optional = features(required(optionalFeatures, WHAT, "optionalFeatures"), "optionalFeatures");
        List<TrackSpec> known = new ArrayList<>();
        Ignored ignored = new Ignored(new HashMap<>());
        for (Document track : required(tracks, WHAT, "tracks")) {
            String type = Json.decode(required(track, WHAT, "track"), TYPE, WHAT + " track");
            Optional<TrackType<?>> found = types.find(type);
            if (found.isPresent()) {
                known.add(Json.decode(track, found.get().fields(), WHAT + " track of type " + type));
                continue;
            }
            String feature = track.get(FEATURE)
                    .filter(name -> optional.contains(name) && !types.features().contains(name))
                    .orElseThrow(() -> new CorruptReplayArtifactException(WHAT + " has a track of unknown type " + type));
            ignored.featureByDirectory().put(Json.decode(track, ID, WHAT + " track").directory(), feature);
        }
        List<ReplayManifest.ArtifactFile> artifactFiles = new ArrayList<>();
        for (File file : required(files, WHAT, "files")) {
            artifactFiles.add(required(file, WHAT, "file").toArtifactFile(ignored));
        }
        List<Long> times = new ArrayList<>();
        for (Barrier barrier : required(barriers, WHAT, "barriers")) {
            times.add(required(required(barrier, WHAT, "barrier").elapsedNanos, WHAT, "barrier elapsedNanos"));
        }
        try {
            return new ReplayManifest(
                    required(format, WHAT, "format"),
                    required,
                    optional,
                    required(replayId, WHAT, "replayId"),
                    required(adapterId, WHAT, "adapterId"),
                    required(protocolVersion, WHAT, "protocolVersion"),
                    new PayloadNumbers(numbers.packets(), numbers.registries()),
                    required(payloadVersion, WHAT, "payloadVersion"),
                    required(durationNanos, WHAT, "durationNanos"),
                    BarrierTimeline.ofTimes(times),
                    known,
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
}
