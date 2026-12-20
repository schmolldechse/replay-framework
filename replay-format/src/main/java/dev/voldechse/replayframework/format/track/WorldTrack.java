package dev.voldechse.replayframework.format.track;

import java.util.Objects;

/**
 * The scene track of one recorded world. It holds the chunks, entities,
 * blocks, effects, boss bars, time, weather and border packets a playback
 * client in that world applies.
 *
 * @param id the replay-unique track identifier
 * @param world the namespaced world key
 * @param dimension the dimension the world was in when the track was created
 */
public record WorldTrack(TrackId id, String world, WorldDimension dimension) implements TrackSpec {

    /** Validates the track identifier, world key and dimension. */
    public WorldTrack {
        Objects.requireNonNull(id, "id");
        TrackValidation.requireWorldKey(world);
        Objects.requireNonNull(dimension, "dimension");
    }

    @Override
    public TrackTypeId type() {
        return TrackTypeId.WORLD;
    }

    @Override
    public TrackKey key() {
        return TrackKey.world(world);
    }

    @Override
    public WorldScope worldScope() {
        return new WorldScope.WorldBound(world);
    }

    @Override
    public String displayName() {
        return TrackNames.world(world);
    }
}
