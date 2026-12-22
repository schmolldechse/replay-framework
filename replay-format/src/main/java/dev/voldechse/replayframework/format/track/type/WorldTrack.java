package dev.voldechse.replayframework.format.track.type;

import dev.voldechse.replayframework.api.document.codec.reflect.RecordCodec;
import dev.voldechse.replayframework.format.track.TrackId;
import dev.voldechse.replayframework.format.track.TrackKey;
import dev.voldechse.replayframework.format.track.TrackSpec;
import dev.voldechse.replayframework.format.track.TrackType;
import dev.voldechse.replayframework.format.track.TrackValidation;
import java.util.Objects;
import java.util.Optional;

/**
 * The scene of one recorded world except its {@link TerrainTrack terrain}: its
 * entities, effects, boss bars, time, weather and border.
 *
 * @param id the identifier of the track
 * @param world the namespaced world key
 * @param dimension the dimension the world was in when it was first recorded
 */
public record WorldTrack(TrackId id, String world, WorldDimension dimension) implements TrackSpec {

    /** The type of these tracks. */
    public static final TrackType<WorldTrack> TYPE = new TrackType<>(
            "replay:world", WorldTrack.class,
            RecordCodec.builder(WorldTrack.class).codec(TrackId.class, TrackId.CODEC).build(),
            TrackType.Content.SCENE);

    /** Validates the world key. */
    public WorldTrack {
        Objects.requireNonNull(id, "id");
        TrackValidation.requireWorldKey(world);
        Objects.requireNonNull(dimension, "dimension");
    }

    /** The key of the track of a world. */
    public static TrackKey key(String world) {
        return new TrackKey(TYPE, TrackValidation.requireWorldKey(world));
    }

    @Override
    public TrackType<WorldTrack> type() {
        return TYPE;
    }

    @Override
    public TrackKey key() {
        return key(world);
    }

    @Override
    public String displayName() {
        return TrackNames.world(world);
    }

    @Override
    public Optional<String> recordedWorld() {
        return Optional.of(world);
    }
}
