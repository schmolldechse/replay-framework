package dev.voldechse.replayframework.adapter;

import dev.voldechse.replayframework.api.recording.RecordingScope;
import dev.voldechse.replayframework.api.recording.ScoreboardSource;
import dev.voldechse.replayframework.format.track.TrackKey;
import dev.voldechse.replayframework.format.track.TrackSubject;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/**
 * One track's contribution to a checkpoint barrier. Each variant carries only
 * the inputs that track type needs: the global track needs the scoreboard,
 * scene and block-state tracks need their world and scope, and a subject
 * state track needs only its subject and scope.
 */
public sealed interface CheckpointTask
        permits CheckpointTask.Global, CheckpointTask.World,
                CheckpointTask.Subject, CheckpointTask.BlockState {

    /** The track key the contribution belongs to. */
    TrackKey key();

    /**
     * Contribution of the global scene track.
     *
     * @param scope the coverage used to filter scene values
     * @param scoreboard the scoreboard the recording records
     */
    record Global(RecordingScope scope, ScoreboardSource scoreboard) implements CheckpointTask {
        public Global {
            Objects.requireNonNull(scope, "scope");
            Objects.requireNonNull(scoreboard, "scoreboard");
        }

        @Override
        public TrackKey key() {
            return TrackKey.global();
        }
    }

    /**
     * Contribution of one world's scene track.
     *
     * @param world the namespaced world key
     * @param scope the coverage that decides which chunks and entities are included
     */
    record World(String world, RecordingScope scope) implements CheckpointTask {
        public World {
            Objects.requireNonNull(world, "world");
            Objects.requireNonNull(scope, "scope");
        }

        @Override
        public TrackKey key() {
            return TrackKey.world(world);
        }
    }

    /**
     * Contribution of one subject's state track.
     *
     * @param subject the subject whose complete state is captured
     * @param scope the coverage that decides in which worlds the subject is found
     * @param kept the subjects the watch keeps, read when the checkpoint opens
     */
    record Subject(
            TrackSubject subject,
            RecordingScope scope,
            Supplier<Set<TrackSubject>> kept) implements CheckpointTask {
        public Subject {
            Objects.requireNonNull(subject, "subject");
            Objects.requireNonNull(scope, "scope");
            Objects.requireNonNull(kept, "kept");
        }

        @Override
        public TrackKey key() {
            return TrackKey.subject(subject);
        }
    }

    /**
     * Contribution of one world's block state track.
     *
     * @param world the namespaced world key
     * @param scope the coverage that decides which chunks' containers are included
     */
    record BlockState(String world, RecordingScope scope) implements CheckpointTask {
        public BlockState {
            Objects.requireNonNull(world, "world");
            Objects.requireNonNull(scope, "scope");
        }

        @Override
        public TrackKey key() {
            return TrackKey.blockState(world);
        }
    }
}
