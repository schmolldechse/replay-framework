package dev.voldechse.replayframework.format.manifest;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.format.CorruptReplayArtifactException;
import dev.voldechse.replayframework.format.ReplayFeatures;
import dev.voldechse.replayframework.format.ReplayFormatVersions;
import dev.voldechse.replayframework.format.UnsupportedReplayFormatException;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import dev.voldechse.replayframework.format.track.TrackId;
import dev.voldechse.replayframework.format.track.TrackSpec;
import dev.voldechse.replayframework.format.track.subject.Presence;
import dev.voldechse.replayframework.format.track.subject.SubjectSpec;
import dev.voldechse.replayframework.format.track.type.GlobalTrack;
import dev.voldechse.replayframework.format.track.type.SubjectTrack;
import dev.voldechse.replayframework.format.track.type.WorldDimension;
import dev.voldechse.replayframework.format.track.type.WorldTrack;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

class ReplayManifestCodecTest {

    private static final String SHA =
            "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
    private static final String REPLAY_ID = "123e4567-e89b-12d3-a456-426614174000";

    @Test
    void encodeIsDeterministicAndRoundTripsCanonicalManifest() throws Exception {
        ReplayManifest.ArtifactFile segment = new ReplayManifest.ArtifactFile(
                ReplayManifest.ArtifactType.SEGMENT, "tracks/0/segments/00000000.segment", 32L, SHA);
        ReplayManifest.ArtifactFile index = new ReplayManifest.ArtifactFile(
                ReplayManifest.ArtifactType.INDEX, "tracks/0/index.bin", 18L, SHA);
        ReplayManifest.ArtifactFile checkpoint = new ReplayManifest.ArtifactFile(
                ReplayManifest.ArtifactType.CHECKPOINT, "tracks/0/checkpoints/00000000.checkpoint", 44L, SHA);
        ReplayManifest first = ReplayManifest.of(
                REPLAY_ID, "paper-26.2", 775, "registry-ä", 1, 30_000L, AT_START,
                List.of(new GlobalTrack(new TrackId(0))), List.of(segment, checkpoint, index));
        ReplayManifest second = ReplayManifest.of(
                first.replayId(), first.adapterId(), first.protocolVersion(), first.registryFingerprint(),
                first.payloadVersion(), first.durationNanos(), first.barriers(), first.tracks(), List.of(index, segment, checkpoint));
        ReplayManifestCodec codec = new ReplayManifestCodec();

        byte[] firstBytes = codec.encode(first);
        byte[] secondBytes = codec.encode(second);

        assertArrayEquals(firstBytes, secondBytes);
        ReplayManifest decoded = codec.decode(firstBytes);
        assertEquals(first, decoded);
        assertEquals(REPLAY_ID, decoded.replayId());
        assertTrue(new String(firstBytes, StandardCharsets.UTF_8).contains("\"type\":\"replay:global\""));
        assertTrue(new String(firstBytes, StandardCharsets.UTF_8).contains("registry-ä"));
    }

    @Test
    void keepsTheSharedBarrierTimeline() throws Exception {
        ReplayManifest.ArtifactFile index = new ReplayManifest.ArtifactFile(
                ReplayManifest.ArtifactType.INDEX, "tracks/0/index.bin", 18L, SHA);
        ReplayManifest manifest = ReplayManifest.of(
                REPLAY_ID, "paper-26.2", 775, "registry", 1, 30_000_000_000L,
                BarrierTimeline.ofTimes(List.of(0L, 15_000_000_000L)),
                List.of(new GlobalTrack(new TrackId(0))), List.of(index));
        ReplayManifestCodec codec = new ReplayManifestCodec();

        byte[] bytes = codec.encode(manifest);
        String json = new String(bytes, StandardCharsets.UTF_8);

        assertTrue(json.contains("\"barriers\":[{\"elapsedNanos\":0},{\"elapsedNanos\":15000000000}]"));
        ReplayManifest decoded = codec.decode(bytes);
        assertEquals(manifest, decoded);
        assertEquals(2, decoded.barriers().size());
        assertEquals(15_000_000_000L, decoded.barriers().elapsedNanos(1));
    }

    @Test
    void keepsTheDimensionOfAWorldTrack() throws Exception {
        WorldDimension dimension = new WorldDimension("minecraft:the_nether", 0, 256);
        ReplayManifest manifest = manifest(List.of(
                new WorldTrack(new TrackId(1), "minecraft:the_nether", dimension)));
        ReplayManifestCodec codec = new ReplayManifestCodec();

        ReplayManifest decoded = codec.decode(codec.encode(manifest));

        assertEquals(manifest, decoded);
        WorldTrack track = (WorldTrack) decoded.tracks().get(1);
        assertEquals(dimension, track.dimension());
        assertEquals("minecraft:the_nether", track.world());
    }

    @Test
    void aWorldTrackWithoutADimensionIsNotAReplay() {
        String json = new String(new ReplayManifestCodec().encode(manifest(List.of(
                new WorldTrack(new TrackId(1), "minecraft:overworld",
                        new WorldDimension("minecraft:overworld", -64, 384))))), StandardCharsets.UTF_8);
        String without = json.replaceAll(",?\\s*\"dimension\"\\s*:\\s*\\{[^}]*\\}", "");
        assertTrue(!without.equals(json));

        assertThrows(CorruptReplayArtifactException.class,
                () -> new ReplayManifestCodec().decode(without.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void keepsWhenASubjectWasPartOfTheRecording() throws Exception {
        TrackSpec player = new SubjectTrack(
                new TrackId(1),
                new SubjectSpec.Player(UUID.fromString("c5298a48-5e37-4249-9e45-6313aae39e65"), "Alex"),
                List.of(
                        new Presence(0L, OptionalLong.of(5_000L)),
                        new Presence(9_000L, OptionalLong.empty())));
        ReplayManifest manifest = manifest(List.of(player));
        ReplayManifestCodec codec = new ReplayManifestCodec();

        ReplayManifest decoded = codec.decode(codec.encode(manifest));

        SubjectTrack state = (SubjectTrack) decoded.tracks().get(1);
        assertEquals(List.of(
                new Presence(0L, OptionalLong.of(5_000L)),
                new Presence(9_000L, OptionalLong.empty())), state.presence());
        assertEquals(OptionalLong.empty(), state.presenceAt(12_000L).orElseThrow().untilNanos());
        assertTrue(state.presenceAt(5_000L).isEmpty());
    }

    @Test
    void presenceIntervalsMustBeInOrderAndApart() {
        SubjectSpec player = new SubjectSpec.Player(UUID.fromString("c5298a48-5e37-4249-9e45-6313aae39e65"), "Alex");

        assertThrows(IllegalArgumentException.class, () -> new SubjectTrack(
                new TrackId(1), player, List.of(
                        new Presence(0L, OptionalLong.of(5L)),
                        new Presence(4L, OptionalLong.empty()))));
        assertThrows(IllegalArgumentException.class, () -> new SubjectTrack(
                new TrackId(1), player, List.of(
                        new Presence(0L, OptionalLong.empty()),
                        new Presence(4L, OptionalLong.empty()))));
    }

    @Test
    void keepsTheTypeOfAnEntityTrack() throws Exception {
        TrackSpec entity = new SubjectTrack(
                new TrackId(1),
                new SubjectSpec.Entity(UUID.fromString("c5298a48-5e37-4249-9e45-6313aae39e65"),
                        "minecraft:chest_minecart", "Cargo"),
                List.of());
        ReplayManifest manifest = manifest(List.of(entity));
        ReplayManifestCodec codec = new ReplayManifestCodec();

        byte[] bytes = codec.encode(manifest);
        String json = new String(bytes, StandardCharsets.UTF_8);

        assertTrue(json.contains("minecraft:chest_minecart"));
        assertEquals(manifest, codec.decode(bytes));
    }

    @Test
    void invalidManifestValuesFailBeforeEncoding() {
        assertThrows(IllegalArgumentException.class,
                () -> ReplayManifest.of("not-a-uuid", "paper-26.2", 775, "registry", 1, 0L, AT_START,
                        List.of(new GlobalTrack(new TrackId(0))), List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> ReplayManifest.of(REPLAY_ID, "paper-26.2", 775, "registry", 1, 0L, AT_START,
                        List.of(new GlobalTrack(new TrackId(0))),
                        List.of(new ReplayManifest.ArtifactFile(
                                ReplayManifest.ArtifactType.INDEX, "/tracks/0/index.bin", 1L, SHA))));
        assertThrows(IllegalArgumentException.class,
                () -> ReplayManifest.of(REPLAY_ID, "paper-26.2", 775, "registry", 1, 0L, AT_START,
                        List.of(new GlobalTrack(new TrackId(0))),
                        List.of(new ReplayManifest.ArtifactFile(
                                ReplayManifest.ArtifactType.INDEX, "tracks/../index.bin", 1L, SHA))));
        assertThrows(IllegalArgumentException.class,
                () -> ReplayManifest.of(REPLAY_ID, "paper-26.2", 775, "registry", 1, 0L, AT_START,
                        List.of(new GlobalTrack(new TrackId(0))),
                        List.of(new ReplayManifest.ArtifactFile(
                                ReplayManifest.ArtifactType.INDEX, "tracks/0/index.bin", 1L, SHA.toUpperCase()))));
    }

    @Test
    void canonicalJsonRoundTripsAndMissingFieldsFailAsCorruptArtifact() throws Exception {
        ReplayManifestCodec codec = new ReplayManifestCodec();

        assertEquals(VALID_JSON, new String(codec.encode(codec.decode(bytes(VALID_JSON))), StandardCharsets.UTF_8));
        assertThrows(CorruptReplayArtifactException.class,
                () -> codec.decode(bytes("{\"format\":1,"
                        + "\"replayId\":\"" + REPLAY_ID + "\"}")));
        assertThrows(CorruptReplayArtifactException.class,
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
                .replace("\"type\":\"replay:global\"", "\"type\":\"replay:global\",\"label\":\"ignored\"");

        assertEquals(codec.decode(bytes(VALID_JSON)), codec.decode(bytes(extended)));
    }

    @Test
    void featureFilesRoundTripAndMustBeDeclared() throws Exception {
        ReplayManifestCodec codec = new ReplayManifestCodec();
        ReplayManifest base = codec.decode(bytes(VALID_JSON));
        ReplayManifest.ArtifactFile diagnostics = ReplayManifest.ArtifactFile.ofFeature(
                ReplayFeatures.DIAGNOSTICS, "diagnostics.json", 12L, SHA);

        ReplayManifest withFeature = ReplayManifest.of(
                base.replayId(), base.adapterId(), base.protocolVersion(), base.registryFingerprint(),
                base.payloadVersion(), base.durationNanos(), base.barriers(), base.tracks(),
                List.of(base.files().getFirst(), diagnostics));

        assertEquals(Set.of(ReplayFeatures.DIAGNOSTICS), withFeature.optionalFeatures());
        assertEquals(withFeature, codec.decode(codec.encode(withFeature)));
        assertEquals(List.of(diagnostics), withFeature.featureFiles(ReplayFeatures.DIAGNOSTICS));
        assertEquals(1, withFeature.files(new GlobalTrack(new TrackId(0))).size());
        assertThrows(IllegalArgumentException.class, () -> new ReplayManifest(
                1, Set.of(), Set.of(), base.replayId(), base.adapterId(),
                base.protocolVersion(), base.registryFingerprint(), base.payloadVersion(),
                base.durationNanos(), base.barriers(), base.tracks(), withFeature.files()));
        assertThrows(IllegalArgumentException.class, () -> ReplayManifest.of(
                base.replayId(), base.adapterId(), base.protocolVersion(), base.registryFingerprint(),
                base.payloadVersion(), base.durationNanos(), base.barriers(), base.tracks(),
                List.of(base.files().getFirst(), ReplayManifest.ArtifactFile.ofFeature(
                        ReplayFeatures.DIAGNOSTICS, "tracks/0/diagnostics.json", 12L, SHA))));
    }

    /** What every reader relies on without asking: a start to seek to and one track for what has no world. */
    @Test
    void aReplayHasAGlobalTrackAndABarrierAtItsStart() {
        TrackSpec world = new WorldTrack(
                new TrackId(0), "minecraft:overworld", new WorldDimension("minecraft:overworld", -64, 384));
        List<ReplayManifest.ArtifactFile> index = List.of(new ReplayManifest.ArtifactFile(
                ReplayManifest.ArtifactType.INDEX, "tracks/0/index.bin", 18L, SHA));
        List<TrackSpec> global = List.of(new GlobalTrack(new TrackId(0)));

        assertThrows(IllegalArgumentException.class, () -> manifest(100L, AT_START, List.of(world), index));
        for (List<Long> times : List.of(List.<Long>of(), List.of(5L), List.of(0L, 101L))) {
            assertThrows(IllegalArgumentException.class,
                    () -> manifest(100L, BarrierTimeline.ofTimes(times), global, index), times.toString());
        }
        assertEquals(2, manifest(100L, BarrierTimeline.ofTimes(List.of(0L, 100L)), global, index).barriers().size());
    }

    private static ReplayManifest manifest(
            long durationNanos, BarrierTimeline barriers, List<TrackSpec> tracks, List<ReplayManifest.ArtifactFile> files) {
        return ReplayManifest.of(REPLAY_ID, "paper-26.2", 775, "registry", 1, durationNanos, barriers, tracks, files);
    }

    @Test
    void anUnknownRequiredFeatureIsUnsupportedWhateverElseTheManifestHolds() {
        ReplayManifestCodec codec = new ReplayManifestCodec();
        for (Supplier<String> later : LATER_VALUES) {
            String json = later.get().replace("\"requiredFeatures\":[]", "\"requiredFeatures\":[\"voice\",\"teams\"]");

            UnsupportedReplayFormatException failure = assertThrows(
                    UnsupportedReplayFormatException.class, () -> codec.decode(bytes(json)));
            assertEquals(Set.of("teams", "voice"), failure.unknownFeatures());
        }
    }

    @Test
    void anUnknownValueWithoutARequiredFeatureIsDamage() {
        ReplayManifestCodec codec = new ReplayManifestCodec();
        for (Supplier<String> later : LATER_VALUES) {
            String json = later.get().replace("\"optionalFeatures\":[]", "\"optionalFeatures\":[\"voice\"]");

            CorruptReplayArtifactException failure = assertThrows(
                    CorruptReplayArtifactException.class, () -> codec.decode(bytes(json)));
            assertEquals(CorruptReplayArtifactException.class, failure.getClass());
        }
    }

    @Test
    void aMalformedRequiredFeatureIsDamage() {
        ReplayManifestCodec codec = new ReplayManifestCodec();
        for (String entry : List.of("\"Not A Name\"", "7", "null")) {
            String json = VALID_JSON.replace("\"requiredFeatures\":[]", "\"requiredFeatures\":[" + entry + "]");

            CorruptReplayArtifactException failure = assertThrows(
                    CorruptReplayArtifactException.class, () -> codec.decode(bytes(json)));
            assertEquals(CorruptReplayArtifactException.class, failure.getClass());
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

    @Test
    void malformedUtf8FailsAsCorruptArtifact() {
        ReplayManifestCodec codec = new ReplayManifestCodec();
        String json = VALID_JSON;
        byte[] malformed = json.getBytes(StandardCharsets.UTF_8);
        int registryOffset = json.indexOf(
                "\"registry\"", json.indexOf("\"registryFingerprint\"") + 1) + 1;
        malformed[registryOffset] = (byte) 0xC3;
        malformed[registryOffset + 1] = 0x28;

        assertThrows(CorruptReplayArtifactException.class, () -> codec.decode(malformed));
    }

    /** A manifest of the global track and the given ones, each with its index. */
    private static ReplayManifest manifest(List<TrackSpec> others) {
        List<TrackSpec> tracks = new ArrayList<>(List.of(new GlobalTrack(new TrackId(0))));
        tracks.addAll(others);
        List<ReplayManifest.ArtifactFile> files = tracks.stream().map(track ->
                new ReplayManifest.ArtifactFile(
                        ReplayManifest.ArtifactType.INDEX, track.directory() + "/index.bin", 18L, SHA))
                .toList();
        return ReplayManifest.of(REPLAY_ID, "paper-26.2", 775, "registry", 1, 0L, AT_START, tracks, files);
    }

    private static final BarrierTimeline AT_START = BarrierTimeline.ofTimes(List.of(0L));

    private static final String VALID_JSON = "{"
            + "\"format\":1,"
            + "\"requiredFeatures\":[],"
            + "\"optionalFeatures\":[],"
            + "\"replayId\":\"" + REPLAY_ID + "\","
            + "\"adapterId\":\"paper-26.2\","
            + "\"protocolVersion\":775,"
            + "\"registryFingerprint\":\"registry\","
            + "\"payloadVersion\":1,"
            + "\"durationNanos\":0,"
            + "\"barriers\":[{\"elapsedNanos\":0}],"
            + "\"tracks\":[{\"type\":\"replay:global\",\"id\":0}],"
            + "\"files\":[{\"type\":\"INDEX\",\"path\":\"tracks/0/index.bin\",\"sizeBytes\":1,"
            + "\"sha256\":\"" + SHA + "\"}]"
            + "}";

    /** What a later version could add: a track type, a subject kind, a file type. */
    private static final List<Supplier<String>> LATER_VALUES = List.of(
            () -> VALID_JSON.replace("\"type\":\"replay:global\"", "\"type\":\"replay:auxiliary\""),
            () -> VALID_JSON.replace("\"type\":\"replay:global\"",
                    "\"type\":\"replay:subject\",\"subject\":{\"kind\":\"block_entity\","
                            + "\"id\":\"" + REPLAY_ID + "\"}"),
            () -> VALID_JSON.replace("\"type\":\"INDEX\"", "\"type\":\"STREAM\""));

    private static byte[] bytes(String json) {
        return json.getBytes(StandardCharsets.UTF_8);
    }
}
