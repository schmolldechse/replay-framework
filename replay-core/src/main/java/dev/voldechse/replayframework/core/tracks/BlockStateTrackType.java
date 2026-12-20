package dev.voldechse.replayframework.core.tracks;

import dev.voldechse.replayframework.adapter.CheckpointTask;
import dev.voldechse.replayframework.format.track.BlockStateTrack;
import dev.voldechse.replayframework.format.track.TrackNames;
import dev.voldechse.replayframework.format.track.TrackTypeId;
import java.util.Optional;

/** Implementation of one world's container state track. */
final class BlockStateTrackType implements TrackType<BlockStateTrack> {

    @Override
    public TrackTypeId id() {
        return TrackTypeId.BLOCK_STATE;
    }

    @Override
    public Class<BlockStateTrack> specType() {
        return BlockStateTrack.class;
    }

    @Override
    public String displayName(BlockStateTrack spec) {
        return TrackNames.name(spec);
    }

    @Override
    public Optional<CheckpointTask> checkpointTask(BlockStateTrack spec, CheckpointInputs inputs) {
        return Optional.of(new CheckpointTask.BlockState(spec.world(), inputs.scope()));
    }
}
