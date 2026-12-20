package dev.voldechse.replayframework.format.track;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Key and type rules of the typed track model. */
class TrackKeyTest {

    private static final String OVERWORLD = "minecraft:overworld";
    private static final TrackSubject ALEX = TrackSubject.player(UUID.randomUUID());

    @Test
    void builtInTypesHaveExplicitKeysAndWorldScopes() {
        TrackId id = new TrackId(0);
        assertEquals(TrackTypeId.GLOBAL, TrackSpec.global(id).type());
        assertEquals(TrackKey.global(), TrackSpec.global(id).key());
        assertEquals(WorldScope.GlobalScene.INSTANCE, TrackSpec.global(id).worldScope());

        WorldDimension dimension = new WorldDimension(OVERWORLD, -64, 384);
        WorldTrack world = TrackSpec.world(id, OVERWORLD, dimension);
        assertEquals(TrackTypeId.WORLD, world.type());
        assertEquals(TrackKey.world(OVERWORLD), world.key());
        assertEquals(new WorldScope.WorldBound(OVERWORLD), world.worldScope());
        assertEquals(Optional.of(OVERWORLD), world.frameWorld());

        SubjectStateTrack state = TrackSpec.subjectState(
                id, SubjectSpec.player(ALEX, "Alex"), List.of());
        assertEquals(TrackTypeId.SUBJECT_STATE, state.type());
        assertEquals(TrackKey.subject(ALEX), state.key());
        assertEquals(WorldScope.NoWorld.INSTANCE, state.worldScope());
        assertEquals(Optional.empty(), state.frameWorld());

        BlockStateTrack block = TrackSpec.blockState(id, OVERWORLD);
        assertEquals(TrackTypeId.BLOCK_STATE, block.type());
        assertEquals(TrackKey.blockState(OVERWORLD), block.key());
        assertEquals(new WorldScope.WorldBound(OVERWORLD), block.worldScope());
    }

    @Test
    void keyVariantsEnforceTheirInputs() {
        assertThrows(IllegalArgumentException.class, () -> TrackKey.world(" "));
        assertThrows(IllegalArgumentException.class, () -> TrackKey.blockState(" "));
        assertEquals(TrackKey.global(), TrackKey.scene(Optional.empty()));
        assertEquals(TrackKey.world(OVERWORLD), TrackKey.scene(Optional.of(OVERWORLD)));
    }

    @Test
    void aManifestHasOneTrackPerKey() {
        WorldDimension dimension = new WorldDimension(OVERWORLD, -64, 384);
        assertDuplicate(TrackSpec.global(new TrackId(0)), TrackSpec.global(new TrackId(1)));
        assertDuplicate(TrackSpec.blockState(new TrackId(1), OVERWORLD),
                TrackSpec.blockState(new TrackId(2), OVERWORLD));
        assertDuplicate(TrackSpec.global(new TrackId(0)),
                TrackSpec.subjectState(new TrackId(1), SubjectSpec.player(ALEX, "Alex"), List.of()),
                TrackSpec.subjectState(new TrackId(2), SubjectSpec.player(ALEX, "Alex again"), List.of()));

        assertEquals(4, manifest(
                TrackSpec.global(new TrackId(0)),
                TrackSpec.world(new TrackId(1), OVERWORLD, dimension),
                TrackSpec.blockState(new TrackId(2), OVERWORLD),
                TrackSpec.subjectState(new TrackId(3), SubjectSpec.player(ALEX, "Alex"), List.of()))
                .tracks().size());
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
                "123e4567-e89b-12d3-a456-426614174000", "paper-26.2", 775, "registry",
                1, 0L, List.of(tracks), indexes);
    }
}
