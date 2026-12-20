package dev.voldechse.replayframework.core.tracks;

import dev.voldechse.replayframework.adapter.CheckpointTask;
import dev.voldechse.replayframework.format.track.GlobalTrack;
import dev.voldechse.replayframework.format.track.TrackKey;
import dev.voldechse.replayframework.format.track.TrackTypeId;
import java.util.Optional;

/** Implementation of the single world-wide scene track. */
final class GlobalTrackType implements TrackType<GlobalTrack> {

    @Override
    public TrackTypeId id() {
        return TrackTypeId.GLOBAL;
    }

    @Override
    public Class<GlobalTrack> specType() {
        return GlobalTrack.class;
    }

    @Override
    public String displayName(GlobalTrack spec) {
        return spec.displayName();
    }

    @Override
    public Optional<CheckpointTask> checkpointTask(TrackKey key, CheckpointInputs inputs) {
        if (!(key instanceof TrackKey.Global)) {
            throw new IllegalArgumentException("global track type needs the global key: " + key);
        }
        return Optional.of(new CheckpointTask.Global(inputs.scope(), inputs.scoreboard()));
    }
}
