package dev.voldechse.replayframework.core.tracks;

import dev.voldechse.replayframework.adapter.CheckpointTask;
import dev.voldechse.replayframework.format.track.TrackKey;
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
        return spec.displayName();
    }

    @Override
    public Optional<CheckpointTask> checkpointTask(TrackKey key, CheckpointInputs inputs) {
        if (!(key instanceof TrackKey.World world)) {
            throw new IllegalArgumentException("world track type needs a world key: " + key);
        }
        return Optional.of(new CheckpointTask.World(world.world(), inputs.scope()));
    }
}
