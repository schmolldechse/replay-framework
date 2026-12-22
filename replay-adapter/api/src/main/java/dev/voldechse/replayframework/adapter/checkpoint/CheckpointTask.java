package dev.voldechse.replayframework.adapter.checkpoint;

import dev.voldechse.replayframework.api.recording.ScoreboardSource;
import dev.voldechse.replayframework.format.track.subject.TrackSubject;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/**
 * What one track type contributes to a checkpoint, with the inputs only that
 * type needs. A task covers every track of its type: which worlds and
 * subjects there are is known when the checkpoint opens, not when it is
 * asked for.
 */
public sealed interface CheckpointTask {

    /**
     * The global scene.
     *
     * @param scoreboard the scoreboard the recording records
     */
    record Global(ScoreboardSource scoreboard) implements CheckpointTask {
        public Global {
            Objects.requireNonNull(scoreboard, "scoreboard");
        }
    }

    /** The chunks of every covered world. */
    record Terrain() implements CheckpointTask {
    }

    /** The scene of every covered world except its terrain. */
    record Worlds() implements CheckpointTask {
    }

    /**
     * The state of the subjects the recording keeps.
     *
     * @param kept asked at the opening point, on the server thread; the
     *             checkpoint holds the state of exactly these
     */
    record Subjects(Supplier<Set<TrackSubject>> kept) implements CheckpointTask {
        public Subjects {
            Objects.requireNonNull(kept, "kept");
        }
    }

    /** The contents of the containers of every covered world. */
    record Containers() implements CheckpointTask {
    }
}
