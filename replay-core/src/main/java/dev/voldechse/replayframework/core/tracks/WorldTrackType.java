package dev.voldechse.replayframework.core.tracks;

import dev.voldechse.replayframework.adapter.CheckpointTask;
import dev.voldechse.replayframework.format.track.TrackNames;
import dev.voldechse.replayframework.format.track.TrackTypeId;
import dev.voldechse.replayframework.format.track.WorldTrack;
import java.util.Optional;

/** Implementation of one world's scene track. */
final class WorldTrackType implements TrackType<WorldTrack> {

    @Override
    public TrackTypeId id() {
        return TrackTypeId.WORLD;
    }

    @Override
    public Class<WorldTrack> specType() {
        return WorldTrack.class;
    }

    @Override
    public String displayName(WorldTrack spec) {
        return TrackNames.name(spec);
    }

    @Override
    public Optional<CheckpointTask> checkpointTask(WorldTrack spec, CheckpointInputs inputs) {
        return Optional.of(new CheckpointTask.World(spec.world(), inputs.scope()));
    }
}
