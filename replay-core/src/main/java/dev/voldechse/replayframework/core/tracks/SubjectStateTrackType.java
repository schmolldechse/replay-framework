package dev.voldechse.replayframework.core.tracks;

import dev.voldechse.replayframework.adapter.CheckpointTask;
import dev.voldechse.replayframework.format.track.SubjectStateTrack;
import dev.voldechse.replayframework.format.track.TrackKey;
import dev.voldechse.replayframework.format.track.TrackTypeId;
import java.util.Optional;

/** Implementation of one subject's state track. */
final class SubjectStateTrackType implements TrackType<SubjectStateTrack> {

    @Override
    public TrackTypeId id() {
        return TrackTypeId.SUBJECT_STATE;
    }

    @Override
    public Class<SubjectStateTrack> specType() {
        return SubjectStateTrack.class;
    }

    @Override
    public String displayName(SubjectStateTrack spec) {
        return spec.displayName();
    }

    @Override
    public Optional<CheckpointTask> checkpointTask(TrackKey key, CheckpointInputs inputs) {
        if (!(key instanceof TrackKey.Subject subject)) {
            throw new IllegalArgumentException("subject track type needs a subject key: " + key);
        }
        return Optional.of(new CheckpointTask.Subject(
                subject.subject(), inputs.scope(), inputs.subjects()));
    }
}
