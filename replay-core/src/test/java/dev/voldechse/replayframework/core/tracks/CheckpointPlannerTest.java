package dev.voldechse.replayframework.core.tracks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;

import dev.voldechse.replayframework.adapter.BarrierCheckpointRequest;
import dev.voldechse.replayframework.adapter.CheckpointTask;
import dev.voldechse.replayframework.api.recording.BlockPosition;
import dev.voldechse.replayframework.api.recording.CuboidRegion;
import dev.voldechse.replayframework.api.recording.RecordingScope;
import dev.voldechse.replayframework.api.recording.ScoreboardSource;
import dev.voldechse.replayframework.format.track.TrackKey;
import dev.voldechse.replayframework.format.track.TrackSubject;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.key.Key;
import org.junit.jupiter.api.Test;

class CheckpointPlannerTest {

    private static final String OVERWORLD = "minecraft:overworld";
    private static final String NETHER = "minecraft:the_nether";
    private static final TrackSubject ALEX = TrackSubject.player(
            UUID.fromString("00000000-0000-0000-0000-00000000000a"));

    @Test
    void buildsOneTypedTaskPerCandidateKey() {
        RecordingScope scope = RecordingScope.builder()
                .addWorld(Key.key(OVERWORLD))
                .addRegion(new CuboidRegion(
                        Key.key(NETHER),
                        new BlockPosition(0, 0, 0),
                        new BlockPosition(15, 15, 15)))
                .build();
        ScoreboardSource scoreboard = ScoreboardSource.mainBoard();

        BarrierCheckpointRequest request = CheckpointPlanner.request(
                scope, scoreboard, () -> Set.of(ALEX));

        assertEquals(
                List.of(
                        TrackKey.global(),
                        TrackKey.world(OVERWORLD),
                        TrackKey.blockState(OVERWORLD),
                        TrackKey.world(NETHER),
                        TrackKey.blockState(NETHER),
                        TrackKey.subject(ALEX)),
                request.tasks().stream().map(CheckpointTask::key).toList());
        CheckpointTask.Global global = assertInstanceOf(
                CheckpointTask.Global.class, request.tasks().getFirst());
        assertSame(scope, global.scope());
        assertSame(scoreboard, global.scoreboard());
        CheckpointTask.World overworld = assertInstanceOf(
                CheckpointTask.World.class, request.tasks().get(1));
        assertEquals(OVERWORLD, overworld.world());
        CheckpointTask.BlockState blocks = assertInstanceOf(
                CheckpointTask.BlockState.class, request.tasks().get(2));
        assertEquals(OVERWORLD, blocks.world());
        CheckpointTask.Subject subject = assertInstanceOf(
                CheckpointTask.Subject.class, request.tasks().getLast());
        assertEquals(ALEX, subject.subject());
        assertSame(scope, subject.scope());
    }

    @Test
    void buildsTasksFromTheRegistryOfTrackTypes() {
        RecordingScope scope = RecordingScope.builder().build();

        BarrierCheckpointRequest request = CheckpointPlanner.request(
                TrackTypeRegistry.builtIns(), scope, ScoreboardSource.mainBoard(), Set::of);

        assertEquals(List.of(TrackKey.global()), request.tasks().stream().map(CheckpointTask::key).toList());
    }
}
