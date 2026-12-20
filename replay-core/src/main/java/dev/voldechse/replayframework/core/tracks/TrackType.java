package dev.voldechse.replayframework.core.tracks;

import dev.voldechse.replayframework.adapter.CheckpointTask;
import dev.voldechse.replayframework.api.recording.RecordingScope;
import dev.voldechse.replayframework.api.recording.ScoreboardSource;
import dev.voldechse.replayframework.format.track.TrackKey;
import dev.voldechse.replayframework.format.track.TrackSpec;
import dev.voldechse.replayframework.format.track.TrackSubject;
import dev.voldechse.replayframework.format.track.TrackTypeId;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * The implementation of one track type. A type owns the manifest identity,
 * display naming and the checkpoint task it contributes; it receives a
 * context exposing the recording inputs, and uses only the inputs its type
 * actually needs.
 *
 * @param <S> the typed track specification this implementation handles
 */
public interface TrackType<S extends TrackSpec> {

    /** The stable namespaced identifier of this track type. */
    TrackTypeId id();

    /** The specification class handled by this implementation. */
    Class<S> specType();

    /** The human-readable name of one track of this type. */
    String displayName(S spec);

    /**
     * Creates the checkpoint task of one track at a barrier.
     *
     * @param key the key identifying the track within the recording
     * @param inputs the inputs of the barrier; each type reads only its own
     * @return the task, or empty when the type has no checkpoint contribution
     */
    Optional<CheckpointTask> checkpointTask(TrackKey key, CheckpointInputs inputs);

    /**
     * Creates the checkpoint task of one typed track specification.
     *
     * @param spec the track specification
     * @param inputs the inputs of the barrier; each type reads only its own
     * @return the task, or empty when the type has no checkpoint contribution
     */
    default Optional<CheckpointTask> checkpointTask(S spec, CheckpointInputs inputs) {
        if (!specType().isInstance(spec)) {
            throw new IllegalArgumentException(
                    "track " + spec.key() + " is not handled by " + id());
        }
        return checkpointTask(spec.key(), inputs);
    }

    /**
     * The inputs available to checkpoint task creation. It is a single value
     * object because all tasks of one barrier belong to one recording; an
     * implementation is expected to read only the accessors relevant to its
     * track type.
     *
     * @param scope the coverage of the watch at the barrier
     * @param scoreboard the scoreboard configured for the recording
     * @param subjects supplies the subjects the watch keeps when the checkpoint opens
     */
    record CheckpointInputs(
            RecordingScope scope,
            ScoreboardSource scoreboard,
            Supplier<Set<TrackSubject>> subjects) {

        public CheckpointInputs {
            Objects.requireNonNull(scope, "scope");
            Objects.requireNonNull(scoreboard, "scoreboard");
            Objects.requireNonNull(subjects, "subjects");
        }
    }
}
