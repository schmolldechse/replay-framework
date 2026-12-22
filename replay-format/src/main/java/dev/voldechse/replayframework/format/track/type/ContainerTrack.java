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
 * The contents of the containers of one world, such as chests and furnaces,
 * which the scene does not show. Each frame names its block.
 *
 * @param id the identifier of the track
 * @param world the namespaced world key
 */
public record ContainerTrack(TrackId id, String world) implements TrackSpec {

    /** The type of these tracks. */
    public static final TrackType<ContainerTrack> TYPE = new TrackType<>(
            "replay:container", ContainerTrack.class,
            RecordCodec.builder(ContainerTrack.class).codec(TrackId.class, TrackId.CODEC).build(),
            TrackType.Content.STATE);

    /** Validates the world key. */
    public ContainerTrack {
        Objects.requireNonNull(id, "id");
        TrackValidation.requireWorldKey(world);
    }

    /** The key of the container track of a world. */
    public static TrackKey key(String world) {
        return new TrackKey(TYPE, TrackValidation.requireWorldKey(world));
    }

    @Override
    public TrackType<ContainerTrack> type() {
        return TYPE;
    }

    @Override
    public TrackKey key() {
        return key(world);
    }

    @Override
    public String displayName() {
        return TrackNames.world(world) + " containers";
    }

    @Override
    public Optional<String> recordedWorld() {
        return Optional.of(world);
    }
}
