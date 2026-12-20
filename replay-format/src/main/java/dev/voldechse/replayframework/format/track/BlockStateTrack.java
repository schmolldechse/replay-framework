package dev.voldechse.replayframework.format.track;

import java.util.Objects;

/**
 * The state track of the blocks of one world that the scene does not show,
 * such as the contents of chests and other containers. Each frame names its
 * block.
 *
 * @param id the replay-unique track identifier
 * @param world the namespaced world key
 */
public record BlockStateTrack(TrackId id, String world) implements TrackSpec {

    /** Validates the track identifier and world key. */
    public BlockStateTrack {
        Objects.requireNonNull(id, "id");
        TrackValidation.requireWorldKey(world);
    }

    @Override
    public TrackTypeId type() {
        return TrackTypeId.BLOCK_STATE;
    }

    @Override
    public TrackKey key() {
        return TrackKey.blockState(world);
    }

    @Override
    public WorldScope worldScope() {
        return new WorldScope.WorldBound(world);
    }

    @Override
    public String displayName() {
        return TrackNames.world(world) + " blocks";
    }
}
