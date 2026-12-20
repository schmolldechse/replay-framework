package dev.voldechse.replayframework.core.tracks;

import dev.voldechse.replayframework.adapter.CheckpointTask;
import dev.voldechse.replayframework.format.track.SubjectStateTrack;
import dev.voldechse.replayframework.format.track.TrackNames;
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
        return TrackNames.name(spec);
    }

    @Override
    public Optional<CheckpointTask> checkpointTask(SubjectStateTrack spec, CheckpointInputs inputs) {
        return Optional.of(new CheckpointTask.Subject(
                spec.subject().id(), inputs.scope(), inputs.subjects()));
    }
}
