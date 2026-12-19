package dev.voldechse.replayframework.adapter.paper.checkpoint;

import dev.voldechse.replayframework.api.recording.RecordingScope;
import dev.voldechse.replayframework.api.recording.ScoreboardSource;
import dev.voldechse.replayframework.format.track.TrackSubject;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * The version's reading of the live world for a checkpoint. All methods run
 * on the server thread, and what they return is detached from the world.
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
     * Detaches the state that cannot be spread over ticks: the entities of
     * the chunks, the values that belong to a world and the state of the
     * subjects the recording keeps.
     *
     * @param scope the scope the checkpoint covers
     * @param scoreboard the scoreboard the recording records
     * @param chunks the chunks the checkpoint covers
     * @param subjects the subjects whose state the recording keeps; the
     *                 checkpoint holds the state of exactly these
     */
    Opening open(
            RecordingScope scope, ScoreboardSource scoreboard, List<ChunkRef> chunks, Set<TrackSubject> subjects);

    /**
     * Detaches the state of one chunk.
     *
     * @return the chunk's state, or {@code null} when it is no longer loaded
     */
    ChunkState chunk(ChunkRef chunk);

    /**
     * The state detached at the opening point.
     *
     * @param packets the scene packets
     * @param subjects the complete state of every subject
     */
    record Opening(List<PacketBlueprint> packets, List<CheckpointSnapshot.Subject> subjects) {
        public Opening {
            packets = List.copyOf(Objects.requireNonNull(packets, "packets"));
            subjects = List.copyOf(Objects.requireNonNull(subjects, "subjects"));
        }
    }

    /**
     * The state of one chunk.
     *
     * @param packets the chunk's packet and its block entities
     * @param blockStates the state packets of its recorded blocks
     */
    record ChunkState(List<PacketBlueprint> packets, List<Object> blockStates) {
        public ChunkState {
            packets = List.copyOf(Objects.requireNonNull(packets, "packets"));
            blockStates = List.copyOf(Objects.requireNonNull(blockStates, "blockStates"));
        }
    }
}
