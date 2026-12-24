package dev.voldechse.replayframework.format.manifest;

import dev.voldechse.replayframework.api.document.Codec;
import dev.voldechse.replayframework.api.document.Field;
import dev.voldechse.replayframework.api.document.codec.Codecs;
import dev.voldechse.replayframework.api.document.codec.reflect.RecordCodec;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.format.CorruptReplayArtifactException;
import dev.voldechse.replayframework.format.ReplayFeatures;
import dev.voldechse.replayframework.format.ReplayFormatVersions;
import dev.voldechse.replayframework.format.UnsupportedReplayFormatException;
import dev.voldechse.replayframework.format.internal.AtomicFiles;
import dev.voldechse.replayframework.format.internal.Json;
import dev.voldechse.replayframework.format.track.type.TrackTypes;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Reads and writes {@code manifest.json}.
 *
 * <p>Writing is deterministic, so equal manifests have equal bytes. Reading
 * decides first whether this framework can read the replay at all: it checks
 * the format version and then the required features, before it looks at any
 * other field, because a newer format or a required feature may change them.
 * Past that gate, unknown fields are ignored, and so are the tracks of
 * optional features the reader does not know: their files stay listed as
 * files of that feature. A track of an unknown type without such a feature is
 * damage.</p>
 */
public final class ReplayManifestCodec {

    private static final String WHAT = "manifest";
    private static final Field<Document> NUMBERS = Codecs.DOCUMENT.field("numbers");
    private static final Codec<ManifestDocument> CODEC = RecordCodec.of(ManifestDocument.class);

    private final TrackTypes types;

    /** Creates a stateless codec that knows the built-in track types. */
    public ReplayManifestCodec() {
        this(TrackTypes.BUILT_IN);
    }

    /**
     * Creates a stateless codec.
     *
     * @param types the track types it reads
     */
    public ReplayManifestCodec(TrackTypes types) {
        this.types = Objects.requireNonNull(types, "types");
    }

    /**
     * Encodes a manifest as canonical UTF-8 JSON.
     *
     * @param manifest manifest to encode
     * @return compact canonical JSON bytes
     */
    public byte[] encode(ReplayManifest manifest) {
        return Json.encode(ManifestDocument.of(Objects.requireNonNull(manifest, "manifest")), CODEC);
    }

    /**
     * Decodes and validates manifest JSON.
     *
     * @param json UTF-8 JSON bytes
     * @return validated manifest
     * @throws CorruptReplayArtifactException when the JSON or its values are invalid,
     *         {@link UnsupportedReplayFormatException} when the format version cannot be
     *         read or a required feature is unknown
     */
    public ReplayManifest decode(byte[] json) throws CorruptReplayArtifactException {
        Document document = Json.parse(json, WHAT);
        Integer format = Json.integer(document, "format", WHAT).orElse(null);
        ReplayFormatVersions.Artifact.MANIFEST.requireReadable(Json.required(format, WHAT, "format"));
        Json.requireKeys(document, WHAT, "requiredFeatures", "optionalFeatures", "barriers", "tracks", "files");
        requireKnownFeatures(document);
        Json.requireKeys(Json.decode(document, NUMBERS, WHAT), WHAT + " numbers", "packets", "registries");
        return Json.decode(document, CODEC, WHAT).toManifest(types);
    }

    /** The only place that refuses a replay for a feature it needs. */
    private void requireKnownFeatures(Document document) throws CorruptReplayArtifactException {
        Set<String> unknown = new TreeSet<>(Json.decode(
                document.node("requiredFeatures").orElseThrow(), Codecs.STRING.listOf(), WHAT));
        try {
            unknown.forEach(ReplayFeatures::requireName);
        } catch (IllegalArgumentException exception) {
            throw new CorruptReplayArtifactException(WHAT + " values are invalid", exception);
        }
        unknown.removeAll(ReplayFeatures.KNOWN);
        unknown.removeAll(types.features());
        if (!unknown.isEmpty()) {
            throw new UnsupportedReplayFormatException(unknown);
        }
    }

    /**
     * Writes a manifest to a new file atomically.
     *
     * @param target final manifest path, must not exist
     * @param manifest manifest to write
     * @throws IOException when the file cannot be written or published
     */
    public void write(Path target, ReplayManifest manifest) throws IOException {
        AtomicFiles.write(target, encode(manifest));
    }

    /**
     * Reads and validates a manifest file.
     *
     * @param source manifest path
     * @return validated manifest
     * @throws IOException when the source cannot be read
     * @throws CorruptReplayArtifactException when the source is invalid
     */
    public ReplayManifest read(Path source) throws IOException, CorruptReplayArtifactException {
        return decode(Files.readAllBytes(Objects.requireNonNull(source, "source")));
    }
}
