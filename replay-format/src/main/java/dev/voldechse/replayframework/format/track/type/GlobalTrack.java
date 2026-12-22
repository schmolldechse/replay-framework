package dev.voldechse.replayframework.format.track.type;

import dev.voldechse.replayframework.api.document.codec.reflect.RecordCodec;
import dev.voldechse.replayframework.format.track.TrackId;
import dev.voldechse.replayframework.format.track.TrackKey;
import dev.voldechse.replayframework.format.track.TrackSpec;
import dev.voldechse.replayframework.format.track.TrackType;
import java.util.Objects;

/**
 * The one track of every replay that belongs to no world. It holds what a
 * playback client applies in every world: chat, the tab list, player profiles
 * and the scoreboard.
 *
 * @param id the identifier of the track
 */
public record GlobalTrack(TrackId id) implements TrackSpec {

    /** The type of this track. */
    public static final TrackType<GlobalTrack> TYPE = new TrackType<>(
            "replay:global", GlobalTrack.class,
            RecordCodec.builder(GlobalTrack.class).codec(TrackId.class, TrackId.CODEC).build(),
            TrackType.Content.SCENE);

    /** The key of this track. */
    public static final TrackKey KEY = new TrackKey(TYPE, "");

    /** Validates that the identifier is present. */
    public GlobalTrack {
        Objects.requireNonNull(id, "id");
    }

    @Override
    public TrackType<GlobalTrack> type() {
        return TYPE;
    }

    @Override
    public TrackKey key() {
        return KEY;
    }

    @Override
    public String displayName() {
        return "Global";
    }
}
