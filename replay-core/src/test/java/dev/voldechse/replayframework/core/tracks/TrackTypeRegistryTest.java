package dev.voldechse.replayframework.core.tracks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.BarrierCheckpointRequest;
import dev.voldechse.replayframework.adapter.CheckpointTask;
import dev.voldechse.replayframework.api.recording.RecordingScope;
import dev.voldechse.replayframework.api.recording.ScoreboardSource;
import dev.voldechse.replayframework.format.track.BlockStateTrack;
import dev.voldechse.replayframework.format.track.GlobalTrack;
import dev.voldechse.replayframework.format.track.SubjectSpec;
import dev.voldechse.replayframework.format.track.SubjectStateTrack;
import dev.voldechse.replayframework.format.track.TrackId;
import dev.voldechse.replayframework.format.track.TrackKey;
import dev.voldechse.replayframework.format.track.TrackSpec;
import dev.voldechse.replayframework.format.track.TrackSubject;
import dev.voldechse.replayframework.format.track.TrackTypeId;
import dev.voldechse.replayframework.format.track.WorldDimension;
import dev.voldechse.replayframework.format.track.WorldTrack;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TrackTypeRegistryTest {

    private static final TrackSubject ALEX = TrackSubject.player(
            UUID.fromString("00000000-0000-0000-0000-00000000000a"));

    @Test
    void knowsEveryBuiltInTrackType() {
        TrackTypeRegistry registry = TrackTypeRegistry.builtIns();

        assertEquals(TrackTypeId.GLOBAL, registry.typeOf(TrackSpec.global(new TrackId(0))).id());
        assertEquals(TrackTypeId.WORLD, registry.typeOf(world(1)).id());
        assertEquals(TrackTypeId.SUBJECT_STATE, registry.typeOf(subject(2)).id());
        assertEquals(TrackTypeId.BLOCK_STATE, registry.typeOf(TrackSpec.blockState(new TrackId(3), "minecraft:overworld")).id());
        assertTrue(registry.find(new TrackTypeId("custom:kind")).isEmpty());
    }

    @Test
    void usesTypeOwnedDisplayNames() {
        TrackTypeRegistry registry = TrackTypeRegistry.builtIns();

        assertEquals("Global", registry.displayName(TrackSpec.global(new TrackId(0))));
        assertEquals("Overworld", registry.displayName(world(1)));
        assertEquals("The Nether blocks",
                registry.displayName(TrackSpec.blockState(new TrackId(2), "minecraft:the_nether")));
        assertEquals("Alex", registry.displayName(subject(3)));
    }

    @Test
    void buildsTypedCheckpointTasksFromKeysAndSpecifications() {
        TrackTypeRegistry registry = TrackTypeRegistry.builtIns();
        RecordingScope scope = RecordingScope.builder().build();
        TrackType.CheckpointInputs inputs = new TrackType.CheckpointInputs(
                scope, ScoreboardSource.mainBoard(), () -> Set.of(ALEX));
        List<TrackKey> keys = List.of(
                TrackKey.global(),
                TrackKey.world("minecraft:overworld"),
                TrackKey.blockState("minecraft:overworld"),
                TrackKey.subject(ALEX));

        BarrierCheckpointRequest request = registry.checkpointRequest(keys, inputs);

        assertEquals(keys, request.tasks().stream().map(CheckpointTask::key).toList());
        assertInstanceOf(CheckpointTask.Global.class, request.tasks().get(0));
        assertInstanceOf(CheckpointTask.World.class, request.tasks().get(1));
        assertInstanceOf(CheckpointTask.BlockState.class, request.tasks().get(2));
        assertInstanceOf(CheckpointTask.Subject.class, request.tasks().get(3));

        BarrierCheckpointRequest fromSpecs = registry.checkpointRequestForTracks(
                List.of(TrackSpec.global(new TrackId(0)), world(1), subject(2)), inputs);
        assertEquals(List.of(CheckpointTask.Global.class, CheckpointTask.World.class, CheckpointTask.Subject.class),
                fromSpecs.tasks().stream().map(Object::getClass).toList());
    }

    @Test
    void rejectsAKeyOfAnotherTrackType() {
        RecordingScope scope = RecordingScope.builder().build();
        TrackType.CheckpointInputs inputs = new TrackType.CheckpointInputs(
                scope, ScoreboardSource.mainBoard(), Set::of);

        assertThrows(IllegalArgumentException.class, () -> new GlobalTrackType().checkpointTask(
                TrackKey.world("minecraft:overworld"), inputs));
        assertThrows(IllegalArgumentException.class, () -> new SubjectStateTrackType().checkpointTask(
                TrackKey.blockState("minecraft:overworld"), inputs));
    }

    private static WorldTrack world(int id) {
        return new WorldTrack(new TrackId(id), "minecraft:overworld", new WorldDimension("minecraft:overworld", -64, 384));
    }

    private static SubjectStateTrack subject(int id) {
        return new SubjectStateTrack(new TrackId(id), SubjectSpec.player(ALEX, "Alex"), List.of());
    }

    private static BlockStateTrack blocks(int id) {
        return new BlockStateTrack(new TrackId(id), "minecraft:overworld");
    }
}
