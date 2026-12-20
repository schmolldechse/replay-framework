package dev.voldechse.replayframework.core.tracks;

import dev.voldechse.replayframework.adapter.CheckpointTask;
import dev.voldechse.replayframework.format.track.BlockStateTrack;
import dev.voldechse.replayframework.format.track.TrackKey;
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
        return spec.displayName();
    }

    @Override
    public Optional<CheckpointTask> checkpointTask(TrackKey key, CheckpointInputs inputs) {
        if (!(key instanceof TrackKey.BlockState block)) {
            throw new IllegalArgumentException("block state track type needs a block state key: " + key);
        }
        return Optional.of(new CheckpointTask.BlockState(block.world(), inputs.scope()));
    }
}
