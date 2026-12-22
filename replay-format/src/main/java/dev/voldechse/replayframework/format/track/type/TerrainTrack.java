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
 * The chunks, blocks and light of one recorded world. They are most of what a
 * replay stores and change little, so they are apart from what moves in the
 * world: a checkpoint holds only the chunks that changed, and looking for a
 * player in another world does not read them.
 *
 * @param id the identifier of the track
 * @param world the namespaced world key
 */
public record TerrainTrack(TrackId id, String world) implements TrackSpec {

    /** The type of these tracks. */
    public static final TrackType<TerrainTrack> TYPE = new TrackType<>(
            "replay:terrain", TerrainTrack.class,
            RecordCodec.builder(TerrainTrack.class).codec(TrackId.class, TrackId.CODEC).build(),
            TrackType.Content.SCENE);

    /** Validates the world key. */
    public TerrainTrack {
        Objects.requireNonNull(id, "id");
        TrackValidation.requireWorldKey(world);
    }

    /** The key of the terrain track of a world. */
    public static TrackKey key(String world) {
        return new TrackKey(TYPE, TrackValidation.requireWorldKey(world));
    }

    @Override
    public TrackType<TerrainTrack> type() {
        return TYPE;
    }

    @Override
    public TrackKey key() {
        return key(world);
    }

    @Override
    public String displayName() {
        return TrackNames.world(world) + " terrain";
    }

    @Override
    public Optional<String> recordedWorld() {
        return Optional.of(world);
    }
}
