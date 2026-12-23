package dev.voldechse.replayframework.format.track.type;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.api.document.codec.reflect.RecordCodec;
import dev.voldechse.replayframework.format.CorruptReplayArtifactException;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import dev.voldechse.replayframework.format.manifest.PayloadNumbers;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.manifest.ReplayManifestCodec;
import dev.voldechse.replayframework.format.track.TrackId;
import dev.voldechse.replayframework.format.track.TrackKey;
import dev.voldechse.replayframework.format.track.TrackSpec;
import dev.voldechse.replayframework.format.track.TrackType;
import dev.voldechse.replayframework.format.track.subject.SubjectSpec;
import dev.voldechse.replayframework.format.track.subject.TrackSubject;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TrackTypesTest {

    private static final String OVERWORLD = "minecraft:overworld";
    private static final WorldDimension DIMENSION = new WorldDimension(OVERWORLD, -64, 384);
    private static final UUID ALEX = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final GlobalTrack GLOBAL = new GlobalTrack(new TrackId(0));

    @Test
    void aKeyIsTheTypeAndWhatDistinguishesTheTrackWithinIt() {
        assertEquals(new WorldTrack(new TrackId(1), OVERWORLD, DIMENSION).key(), WorldTrack.key(OVERWORLD));
        assertNotEquals(WorldTrack.key(OVERWORLD), ContainerTrack.key(OVERWORLD));
        assertNotEquals(SubjectTrack.key(TrackSubject.player(ALEX)), SubjectTrack.key(TrackSubject.entity(ALEX)));
        assertThrows(IllegalArgumentException.class, () -> WorldTrack.key(" "));
        assertThrows(IllegalArgumentException.class, () -> ContainerTrack.key(" "));
    }

    @Test
    void onlyTheTracksOfAWorldHaveOne() {
        assertEquals(Optional.of(OVERWORLD), new WorldTrack(new TrackId(1), OVERWORLD, DIMENSION).recordedWorld());
        assertEquals(Optional.of(OVERWORLD), new ContainerTrack(new TrackId(1), OVERWORLD).recordedWorld());
        assertEquals(Optional.empty(), GLOBAL.recordedWorld());
        assertEquals(Optional.empty(), alex(1, "Alex").recordedWorld());
    }

    @Test
    void aManifestHasOneTrackPerKey() {
        assertDuplicate(GLOBAL, new GlobalTrack(new TrackId(1)));
        assertDuplicate(GLOBAL, new ContainerTrack(new TrackId(1), OVERWORLD), new ContainerTrack(new TrackId(2), OVERWORLD));
        assertDuplicate(GLOBAL, alex(1, "Alex"), alex(2, "Alex again"));

        assertEquals(4, manifest(
                GLOBAL,
                new WorldTrack(new TrackId(1), OVERWORLD, DIMENSION),
                new ContainerTrack(new TrackId(2), OVERWORLD),
                alex(3, "Alex")).tracks().size());
    }

    @Test
    void anIdentifierHasOneMeaning() {
        assertThrows(IllegalArgumentException.class, () -> TrackTypes.BUILT_IN.with(WorldTrack.TYPE));
        assertThrows(IllegalArgumentException.class, () -> new TrackType<>(
                "no namespace", GlobalTrack.class, GlobalTrack.TYPE.fields(), TrackType.Content.SCENE, Optional.empty()));
    }

    /** A new kind of track is a class with its type; nothing of the format changes for it. */
    @Test
    void aReaderThatKnowsAnAddedTypeReadsItsTracks() throws Exception {
        NoteTrack notes = new NoteTrack(new TrackId(1), "Trainer", 3);
        ReplayManifest manifest = manifest(GLOBAL, notes);
        ReplayManifestCodec codec = new ReplayManifestCodec(TrackTypes.BUILT_IN.with(NoteTrack.TYPE));

        ReplayManifest decoded = codec.decode(codec.encode(manifest));

        assertEquals(java.util.Set.of(NoteTrack.FEATURE), manifest.optionalFeatures());
        assertEquals(manifest, decoded);
        assertEquals(notes, decoded.tracks().get(1));
        assertEquals(1, decoded.files(notes).size());
    }

    /** An older framework plays the replay without the tracks it does not know, but still sees their files. */
    @Test
    void aReaderThatDoesNotKnowTheFeatureOfATrackLeavesItOut() throws Exception {
        ReplayManifest manifest = manifest(GLOBAL, new NoteTrack(new TrackId(1), "Trainer", 3), alex(2, "Alex"));

        ReplayManifest decoded = new ReplayManifestCodec().decode(new ReplayManifestCodec().encode(manifest));

        assertEquals(List.of(GLOBAL, alex(2, "Alex")), decoded.tracks());
        assertEquals(
                manifest.files().stream().map(ReplayManifest.ArtifactFile::path).toList(),
                decoded.files().stream().map(ReplayManifest.ArtifactFile::path).toList());
        assertEquals(List.of("tracks/1/index.bin"), decoded.featureFiles(NoteTrack.FEATURE).stream()
                .map(ReplayManifest.ArtifactFile::path).toList());
    }

    @Test
    void anUnknownTypeWithoutAnUnknownFeatureIsDamage() {
        String json = new String(new ReplayManifestCodec().encode(
                manifest(GLOBAL, new NoteTrack(new TrackId(1), "Trainer", 3))), StandardCharsets.UTF_8);

        for (String damaged : List.of(
                json.replace("\"feature\":\"notes\",", ""),
                json.replace("\"optionalFeatures\":[\"notes\"]", "\"optionalFeatures\":[]"))) {
            assertNotEquals(json, damaged);
            assertThrows(CorruptReplayArtifactException.class,
                    () -> new ReplayManifestCodec().decode(damaged.getBytes(StandardCharsets.UTF_8)));
        }
    }

    /** A track type of an optional feature that the format knows nothing of. */
    record NoteTrack(TrackId id, String author, int notes) implements TrackSpec {

        static final String FEATURE = "notes";
        static final TrackType<NoteTrack> TYPE = new TrackType<>(
                "test:notes", NoteTrack.class,
                RecordCodec.builder(NoteTrack.class).codec(TrackId.class, TrackId.CODEC).build(),
                TrackType.Content.OWN, Optional.of(FEATURE));

        @Override
        public TrackType<NoteTrack> type() {
            return TYPE;
        }

        @Override
        public TrackKey key() {
            return new TrackKey(TYPE, author);
        }

        @Override
        public String displayName() {
            return "Notes of " + author;
        }
    }

    private static SubjectTrack alex(int id, String name) {
        return new SubjectTrack(new TrackId(id), new SubjectSpec.Player(ALEX, name), List.of());
    }

    private static void assertDuplicate(TrackSpec... tracks) {
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class, () -> manifest(tracks));
        assertTrue(failure.getMessage().startsWith("duplicate track:"), failure.getMessage());
    }

    /** A manifest with the tracks and one index per track. */
    private static ReplayManifest manifest(TrackSpec... tracks) {
        List<ReplayManifest.ArtifactFile> indexes = new ArrayList<>();
        for (TrackSpec track : tracks) {
            indexes.add(new ReplayManifest.ArtifactFile(
                    ReplayManifest.ArtifactType.INDEX, track.directory() + "/index.bin", 18L, "0".repeat(64)));
        }
        return ReplayManifest.of(
                "123e4567-e89b-12d3-a456-426614174000", "paper-26.2", 775, new PayloadNumbers(List.of(), Map.of()),
                1, 0L, BarrierTimeline.ofTimes(List.of(0L)), List.of(tracks), indexes);
    }
}
