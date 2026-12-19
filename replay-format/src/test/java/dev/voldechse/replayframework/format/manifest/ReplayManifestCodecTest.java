package dev.voldechse.replayframework.format.manifest;

import dev.voldechse.replayframework.format.CorruptReplayArtifactException;
import dev.voldechse.replayframework.format.ReplayFeatures;
import dev.voldechse.replayframework.format.ReplayFormatVersions;
import dev.voldechse.replayframework.format.track.TrackDescriptor;
import dev.voldechse.replayframework.format.UnsupportedReplayFormatException;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReplayManifestCodecTest {

    private static final String SHA =
            "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

    @Test
    void encodeIsDeterministicAndRoundTripsCanonicalManifest() throws Exception {
        ReplayManifest.ArtifactFile segment = new ReplayManifest.ArtifactFile(
                ReplayManifest.ArtifactType.SEGMENT,
                "tracks/0/segments/00000000.segment",
                32L,
                SHA);
        ReplayManifest.ArtifactFile index = new ReplayManifest.ArtifactFile(
                ReplayManifest.ArtifactType.INDEX,
                "tracks/0/index.bin",
                18L,
                SHA);
        ReplayManifest.ArtifactFile checkpoint = new ReplayManifest.ArtifactFile(
                ReplayManifest.ArtifactType.CHECKPOINT,
                "tracks/0/checkpoints/00000000.checkpoint",
                44L,
                SHA);
        ReplayManifest first = ReplayManifest.of(
                "123e4567-e89b-12d3-a456-426614174000",
                "paper-26.2",
                775,
                "registry-ä",
                1,
                30_000L,
                List.of(TrackDescriptor.global(0)),
                List.of(segment, checkpoint, index));
        ReplayManifest second = ReplayManifest.of(
                first.replayId(),
                first.adapterId(),
                first.protocolVersion(),
                first.registryFingerprint(),
                first.payloadVersion(),
                first.durationNanos(),
                first.tracks(),
                List.of(index, segment, checkpoint));
        ReplayManifestCodec codec = new ReplayManifestCodec();

        byte[] firstBytes = codec.encode(first);
        byte[] secondBytes = codec.encode(second);

        assertArrayEquals(firstBytes, secondBytes);
        ReplayManifest decoded = codec.decode(firstBytes);
        assertEquals(first, decoded);
        assertEquals(
                "123e4567-e89b-12d3-a456-426614174000",
                decoded.replayId());
        assertTrue(new String(firstBytes, StandardCharsets.UTF_8).contains("registry-ä"));
        assertEquals("registry-ä", decoded.registryFingerprint());
    }

    @Test
    void keepsTheDimensionOfAWorldTrack() throws Exception {
        dev.voldechse.replayframework.format.track.WorldDimension dimension =
                new dev.voldechse.replayframework.format.track.WorldDimension("minecraft:the_nether", 0, 256);
        ReplayManifest manifest = ReplayManifest.of(
                "123e4567-e89b-12d3-a456-426614174000", "paper-26.2", 775, "registry", 1, 0L,
                List.of(TrackDescriptor.world(1, "minecraft:the_nether", dimension)),
                List.of(new ReplayManifest.ArtifactFile(
                        ReplayManifest.ArtifactType.INDEX, "tracks/1/index.bin", 18L, SHA)));
        ReplayManifestCodec codec = new ReplayManifestCodec();

        ReplayManifest decoded = codec.decode(codec.encode(manifest));

        assertEquals(manifest, decoded);
        assertEquals(java.util.Optional.of(dimension), decoded.tracks().get(0).dimension());
    }

    @Test
    void aWorldTrackWithoutADimensionIsNotAReplay() {
        String json = new String(new ReplayManifestCodec().encode(ReplayManifest.of(
                "123e4567-e89b-12d3-a456-426614174000", "paper-26.2", 775, "registry", 1, 0L,
                List.of(TrackDescriptor.world(1, "minecraft:overworld",
                        new dev.voldechse.replayframework.format.track.WorldDimension("minecraft:overworld", -64, 384))),
                List.of(new ReplayManifest.ArtifactFile(
                        ReplayManifest.ArtifactType.INDEX, "tracks/1/index.bin", 18L, SHA)))),
                StandardCharsets.UTF_8);
        String without = json.replaceAll(",?\\s*\"dimension\"\\s*:\\s*\\{[^}]*\\}", "");
        assertTrue(!without.equals(json));

        assertThrows(CorruptReplayArtifactException.class,
                () -> new ReplayManifestCodec().decode(without.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void keepsWhenASubjectWasPartOfTheRecording() throws Exception {
        TrackDescriptor player = TrackDescriptor.state(
                1, dev.voldechse.replayframework.format.track.TrackSubject.player(
                        java.util.UUID.fromString("c5298a48-5e37-4249-9e45-6313aae39e65")), "Alex")
                .withPresence(List.of(
                        new TrackDescriptor.Presence(0L, java.util.OptionalLong.of(5_000L)),
                        new TrackDescriptor.Presence(9_000L, java.util.OptionalLong.empty())));
        ReplayManifest manifest = ReplayManifest.of(
                "123e4567-e89b-12d3-a456-426614174000", "paper-26.2", 775, "registry", 1, 0L,
                List.of(player),
                List.of(new ReplayManifest.ArtifactFile(
                        ReplayManifest.ArtifactType.INDEX, "tracks/1/index.bin", 18L, SHA)));
        ReplayManifestCodec codec = new ReplayManifestCodec();

        ReplayManifest decoded = codec.decode(codec.encode(manifest));

        assertEquals(player.presence(), decoded.tracks().getFirst().presence());
        assertEquals(java.util.Optional.of(new TrackDescriptor.Presence(9_000L, java.util.OptionalLong.empty())),
                decoded.tracks().getFirst().presenceAt(12_000L));
        assertEquals(java.util.Optional.empty(), decoded.tracks().getFirst().presenceAt(5_000L));
    }

    @Test
    void presenceIntervalsMustBeInOrderApartAndOnlyOnASubjectTrack() {
        TrackDescriptor player = TrackDescriptor.state(
                1, dev.voldechse.replayframework.format.track.TrackSubject.player(
                        java.util.UUID.fromString("c5298a48-5e37-4249-9e45-6313aae39e65")), "Alex");

        assertThrows(IllegalArgumentException.class, () -> player.withPresence(List.of(
                new TrackDescriptor.Presence(0L, java.util.OptionalLong.of(5L)),
                new TrackDescriptor.Presence(4L, java.util.OptionalLong.empty()))));
        assertThrows(IllegalArgumentException.class, () -> player.withPresence(List.of(
                new TrackDescriptor.Presence(0L, java.util.OptionalLong.empty()),
                new TrackDescriptor.Presence(4L, java.util.OptionalLong.empty()))));
        assertThrows(IllegalArgumentException.class, () -> TrackDescriptor.global(0).withPresence(List.of(
                new TrackDescriptor.Presence(0L, java.util.OptionalLong.empty()))));
    }

    @Test
    void keepsTheTypeOfAnEntityTrack() throws Exception {
        TrackDescriptor entity = TrackDescriptor.state(
                1, dev.voldechse.replayframework.format.track.TrackSubject.entity(
                        java.util.UUID.fromString("c5298a48-5e37-4249-9e45-6313aae39e65")),
                "minecraft:chest_minecart", "Cargo");
        ReplayManifest manifest = ReplayManifest.of(
                "123e4567-e89b-12d3-a456-426614174000", "paper-26.2", 775, "registry", 1, 0L,
                List.of(entity), List.of(new ReplayManifest.ArtifactFile(
                        ReplayManifest.ArtifactType.INDEX, "tracks/1/index.bin", 18L, SHA)));
        ReplayManifestCodec codec = new ReplayManifestCodec();

        byte[] bytes = codec.encode(manifest);

        assertTrue(new String(bytes, StandardCharsets.UTF_8).contains("\"type\": \"minecraft:chest_minecart\"")
                || new String(bytes, StandardCharsets.UTF_8).contains("\"type\":\"minecraft:chest_minecart\""));
        assertEquals(manifest, codec.decode(bytes));
    }

    @Test
    void invalidManifestValuesFailBeforeEncoding() {
        assertThrows(
                IllegalArgumentException.class,
                () -> ReplayManifest.of(
                        "not-a-uuid", "paper-26.2", 775, "registry", 1, 0L, List.of(), List.of()));
        assertThrows(
                IllegalArgumentException.class,
                () -> ReplayManifest.of(
                        "123e4567-e89b-12d3-a456-426614174000",
                        "paper-26.2", 775, "registry", 1, 0L,
                        List.of(TrackDescriptor.global(0)),
                        List.of(new ReplayManifest.ArtifactFile(
                                ReplayManifest.ArtifactType.INDEX,
                                "/tracks/0/index.bin", 1L, SHA))));
        assertThrows(
                IllegalArgumentException.class,
                () -> ReplayManifest.of(
                        "123e4567-e89b-12d3-a456-426614174000",
                        "paper-26.2", 775, "registry", 1, 0L,
                        List.of(TrackDescriptor.global(0)),
                        List.of(new ReplayManifest.ArtifactFile(
                                ReplayManifest.ArtifactType.INDEX,
                                "tracks/../index.bin", 1L, SHA))));
        assertThrows(
                IllegalArgumentException.class,
                () -> ReplayManifest.of(
                        "123e4567-e89b-12d3-a456-426614174000",
                        "paper-26.2", 775, "registry", 1, 0L,
                        List.of(TrackDescriptor.global(0)),
                        List.of(new ReplayManifest.ArtifactFile(
                                ReplayManifest.ArtifactType.INDEX,
                                "tracks/0/index.bin", 1L, SHA.toUpperCase()))));
    }

    @Test
    void canonicalJsonRoundTripsAndMissingFieldsFailAsCorruptArtifact() throws Exception {
        ReplayManifestCodec codec = new ReplayManifestCodec();

        assertEquals(VALID_JSON, new String(
                codec.encode(codec.decode(bytes(VALID_JSON))), StandardCharsets.UTF_8));
        assertThrows(
                CorruptReplayArtifactException.class,
                () -> codec.decode(bytes("{\"format\":1,"
                        + "\"replayId\":\"123e4567-e89b-12d3-a456-426614174000\"}")));
        assertThrows(
                CorruptReplayArtifactException.class,
                () -> codec.decode(bytes(VALID_JSON.replace("\"format\":1,", ""))));
    }

    @Test
    void newerFormatIsUnsupportedEvenWhenItsFieldsAreUnknown() {
        ReplayManifestCodec codec = new ReplayManifestCodec();
        String newer = "{\"format\":2,\"tracks\":{\"layout\":\"changed\"},\"replayId\":42}";

        UnsupportedReplayFormatException failure = assertThrows(
                UnsupportedReplayFormatException.class, () -> codec.decode(bytes(newer)));
        assertEquals(ReplayFormatVersions.Artifact.MANIFEST, failure.artifact());
        assertEquals(2, failure.version());
    }

    @Test
    void unknownFieldsAreIgnored() throws Exception {
        ReplayManifestCodec codec = new ReplayManifestCodec();
        String extended = VALID_JSON
                .replace("\"durationNanos\":0,", "\"durationNanos\":0,\"addedLater\":{\"a\":[1,2]},")
                .replace("\"label\":\"\"", "\"label\":\"\",\"color\":\"red\"");

        assertEquals(codec.decode(bytes(VALID_JSON)), codec.decode(bytes(extended)));
    }

    @Test
    void featureFilesRoundTripAndMustBeDeclared() throws Exception {
        ReplayManifestCodec codec = new ReplayManifestCodec();
        ReplayManifest base = codec.decode(bytes(VALID_JSON));
        ReplayManifest.ArtifactFile diagnostics = ReplayManifest.ArtifactFile.ofFeature(
                ReplayFeatures.DIAGNOSTICS, "diagnostics.json", 12L, SHA);

        ReplayManifest withFeature = base.withOptionalFeature(
                ReplayFeatures.DIAGNOSTICS, List.of(diagnostics));

        assertEquals(withFeature, codec.decode(codec.encode(withFeature)));
        assertEquals(List.of(diagnostics), withFeature.featureFiles(ReplayFeatures.DIAGNOSTICS));
        assertEquals(1, withFeature.files(TrackDescriptor.global(0)).size());
        assertThrows(IllegalArgumentException.class, () -> new ReplayManifest(
                1, java.util.Set.of(), java.util.Set.of(), base.replayId(), base.adapterId(),
                base.protocolVersion(), base.registryFingerprint(), base.payloadVersion(),
                base.durationNanos(), base.tracks(),
                List.of(base.files().get(0), diagnostics)));
        assertThrows(IllegalArgumentException.class, () -> ReplayManifest.ArtifactFile.ofFeature(
                ReplayFeatures.DIAGNOSTICS, "tracks/0/diagnostics.json", 12L, SHA));
    }

    @Test
    void anUnknownRequiredFeatureIsUnsupportedWhateverElseTheManifestHolds() {
        ReplayManifestCodec codec = new ReplayManifestCodec();
        for (String laterValue : LATER_VALUES) {
            String json = laterValue.replace("\"requiredFeatures\":[]", "\"requiredFeatures\":[\"voice\",\"teams\"]");

            UnsupportedReplayFormatException failure = assertThrows(
                    UnsupportedReplayFormatException.class, () -> codec.decode(bytes(json)), json);
            assertEquals(java.util.Set.of("teams", "voice"), failure.unknownFeatures());
        }
    }

    @Test
    void anUnknownValueWithoutARequiredFeatureIsDamage() {
        ReplayManifestCodec codec = new ReplayManifestCodec();
        for (String laterValue : LATER_VALUES) {
            String json = laterValue.replace("\"optionalFeatures\":[]", "\"optionalFeatures\":[\"voice\"]");

            CorruptReplayArtifactException failure = assertThrows(
                    CorruptReplayArtifactException.class, () -> codec.decode(bytes(json)), json);
            assertEquals(CorruptReplayArtifactException.class, failure.getClass(), json);
        }
    }

    @Test
    void aMalformedRequiredFeatureIsDamage() {
        ReplayManifestCodec codec = new ReplayManifestCodec();
        for (String entry : List.of("\"Not A Name\"", "7", "null")) {
            String json = VALID_JSON.replace("\"requiredFeatures\":[]", "\"requiredFeatures\":[" + entry + "]");

            CorruptReplayArtifactException failure = assertThrows(
                    CorruptReplayArtifactException.class, () -> codec.decode(bytes(json)), json);
            assertEquals(CorruptReplayArtifactException.class, failure.getClass(), json);
        }
    }

    @Test
    void filesOfAnUnknownOptionalFeatureAreRead() throws Exception {
        String json = VALID_JSON
                .replace("\"optionalFeatures\":[]", "\"optionalFeatures\":[\"voice\"]")
                .replace("\"files\":[", "\"files\":[{\"type\":\"FEATURE\",\"feature\":\"voice\","
                        + "\"path\":\"voice/0.bin\",\"sizeBytes\":1,\"sha256\":\"" + SHA + "\"},");

        ReplayManifest manifest = new ReplayManifestCodec().decode(bytes(json));

        assertEquals(1, manifest.featureFiles("voice").size());
        assertEquals(1, manifest.tracks().size());
    }

    private static final String VALID_JSON = "{"
            + "\"format\":1,"
            + "\"requiredFeatures\":[],"
            + "\"optionalFeatures\":[],"
            + "\"replayId\":\"123e4567-e89b-12d3-a456-426614174000\","
            + "\"adapterId\":\"paper-26.2\","
            + "\"protocolVersion\":775,"
            + "\"registryFingerprint\":\"registry\","
            + "\"payloadVersion\":1,"
            + "\"durationNanos\":0,"
            + "\"tracks\":[{\"id\":0,\"kind\":\"GLOBAL\",\"label\":\"\"}],"
            + "\"files\":[{\"type\":\"INDEX\",\"path\":\"tracks/0/index.bin\",\"sizeBytes\":1,"
            + "\"sha256\":\"" + SHA + "\"}]"
            + "}";

    /** What a later version could add: a track kind, a subject kind, a file type. */
    private static final List<String> LATER_VALUES = List.of(
            VALID_JSON.replace("\"kind\":\"GLOBAL\"", "\"kind\":\"AUXILIARY\""),
            VALID_JSON.replace("\"kind\":\"GLOBAL\"", "\"kind\":\"STATE\",\"subjectKind\":\"BLOCK_ENTITY\","
                    + "\"subjectId\":\"123e4567-e89b-12d3-a456-426614174000\""),
            VALID_JSON.replace("\"type\":\"INDEX\"", "\"type\":\"STREAM\""));

    private static byte[] bytes(String json) {
        return json.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void malformedUtf8FailsAsCorruptArtifact() {
        ReplayManifestCodec codec = new ReplayManifestCodec();
        String json = "{"
                + "\"replayId\":\"123e4567-e89b-12d3-a456-426614174000\","
                + "\"adapterId\":\"paper-26.2\","
                + "\"protocolVersion\":775,"
                + "\"registryFingerprint\":\"registry\","
                + "\"format\":1,"
                + "\"durationNanos\":0,"
                + "\"tracks\":[],"
                + "\"files\":[]"
                + "}";
        byte[] malformed = json.getBytes(StandardCharsets.UTF_8);
        int registryOffset = json.indexOf(
                "\"registry\"", json.indexOf("\"registryFingerprint\"") + 1) + 1;
        malformed[registryOffset] = (byte) 0xC3;
        malformed[registryOffset + 1] = 0x28;

        assertThrows(
                CorruptReplayArtifactException.class,
                () -> codec.decode(malformed));
    }
}
