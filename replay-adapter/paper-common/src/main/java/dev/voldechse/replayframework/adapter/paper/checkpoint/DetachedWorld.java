package dev.voldechse.replayframework.adapter.paper.checkpoint;

import dev.voldechse.replayframework.api.recording.RecordingScope;
import dev.voldechse.replayframework.api.recording.ScoreboardSource;
import dev.voldechse.replayframework.format.track.TrackSubject;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The version's reading of the live world for checkpoints. Each method serves
 * one kind of checkpoint task and takes only the inputs that task needs. All
 * methods run on the server thread; the returned values are detached from the
 * live world.
 *
 * <p>The {@link CheckpointSnapshotter} decides which chunks a checkpoint
 * covers and when each is read; this seam only reads.</p>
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
     * @param scope the scope the checkpoint covers
     * @param scoreboard the scoreboard the recording records
     */
    List<PacketBlueprint> globalPackets(RecordingScope scope, ScoreboardSource scoreboard);

    /**
     * Detaches the world scene of one world: its world values, entities and
     * their scene packets for the given chunks. It does not read subjects,
     * blocks or global values.
     *
     * @param scope the scope the checkpoint covers
     * @param world the namespaced world key
     * @param chunks the selected chunks of that world
     */
    List<PacketBlueprint> worldPackets(RecordingScope scope, String world, List<ChunkRef> chunks);

    /**
     * Detaches the complete state packets of the requested subjects. Subjects
     * that are not present in the scope are omitted or have an empty list.
     *
     * @param scope the scope the checkpoint covers
     * @param subjects the subjects whose state is kept
     * @return state packets by subject identity
     */
    Map<TrackSubject, CheckpointSnapshot.Subject> subjectPackets(RecordingScope scope, Set<TrackSubject> subjects);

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
            packets = List.copyOf(java.util.Objects.requireNonNull(packets, "packets"));
            blockStates = List.copyOf(java.util.Objects.requireNonNull(blockStates, "blockStates"));
        }
    }
}
