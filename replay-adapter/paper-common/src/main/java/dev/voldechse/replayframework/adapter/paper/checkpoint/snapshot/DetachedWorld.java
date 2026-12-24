package dev.voldechse.replayframework.adapter.paper.checkpoint.snapshot;

import dev.voldechse.replayframework.adapter.capture.Coverage;
import dev.voldechse.replayframework.adapter.paper.checkpoint.CheckpointCoverage;
import dev.voldechse.replayframework.adapter.paper.checkpoint.CheckpointSnapshot;
import dev.voldechse.replayframework.adapter.paper.checkpoint.ChunkRef;
import dev.voldechse.replayframework.adapter.paper.checkpoint.PacketBlueprint;
import dev.voldechse.replayframework.api.recording.ScoreboardSource;
import dev.voldechse.replayframework.format.track.subject.TrackSubject;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * The version's reading of the live world for checkpoints. Each method serves
 * one kind of checkpoint task and takes only the inputs that task needs. All
 * methods run on the server thread. The returned values are detached from the
 * live world.
 *
 * <p>The {@link CheckpointSnapshotter} decides which chunks a checkpoint covers and when each is
 * read. This interface only reads.</p>
 */
public interface DetachedWorld {

    /**
     * The checkpoint descriptors this world can generate.
     *
     * <p>The assembler validates this declaration against the registry. A
     * world that forgets a state fails at adapter start instead of writing an
     * incomplete checkpoint.</p>
     */
    CheckpointCoverage coverage();

    /**
     * Detaches the global scene packets of one checkpoint: values that belong
     * to no world, such as the player list and the scoreboard.
     *
     * @param coverage what the checkpoint covers
     * @param scoreboard the scoreboard the recording records
     */
    List<PacketBlueprint> globalPackets(Coverage coverage, ScoreboardSource scoreboard);

    /**
     * Detaches the world scene of one world: its world values, entities and
     * their scene packets for the given chunks. It does not read subjects,
     * blocks or global values.
     *
     * @param coverage what the checkpoint covers
     * @param world the namespaced world key
     * @param chunks the selected chunks of that world
     */
    List<PacketBlueprint> worldPackets(Coverage coverage, String world, List<ChunkRef> chunks);

    /**
     * Detaches the complete state of subjects, wherever they are: a player who
     * changes worlds keeps its state.
     *
     * @param subjects the subjects whose state is kept
     * @return the state of each of them that is loaded and has any
     */
    List<CheckpointSnapshot.Subject> subjectPackets(Set<TrackSubject> subjects);

    /**
     * Detaches the state of one chunk.
     *
     * @return the chunk's state, or {@code null} when it is no longer loaded
     */
    ChunkState chunk(ChunkRef chunk);

    /**
     * The state of one chunk.
     *
     * @param packets the scene packets of the chunk
     * @param blockStates the state packets of its recorded blocks
     */
    record ChunkState(List<PacketBlueprint> packets, List<Object> blockStates) {
        public ChunkState {
            packets = List.copyOf(Objects.requireNonNull(packets, "packets"));
            blockStates = List.copyOf(Objects.requireNonNull(blockStates, "blockStates"));
        }
    }
}
