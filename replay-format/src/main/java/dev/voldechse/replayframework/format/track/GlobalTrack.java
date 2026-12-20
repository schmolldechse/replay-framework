package dev.voldechse.replayframework.format.track;

import java.util.Objects;

/**
 * The single world-wide scene track of a replay. It holds global scene
 * packets, such as chat, the tab list, player profiles and the scoreboard,
 * that a playback client applies in every world.
 *
 * @param id the replay-unique track identifier
 */
public record GlobalTrack(TrackId id) implements TrackSpec {

    /** Validates the track identifier. */
    public GlobalTrack {
        Objects.requireNonNull(id, "id");
    }

    @Override
    public TrackTypeId type() {
        return TrackTypeId.GLOBAL;
    }

    @Override
    public TrackKey key() {
        return TrackKey.Global.INSTANCE;
    }

    @Override
    public WorldScope worldScope() {
        return WorldScope.GlobalScene.INSTANCE;
    }

    @Override
    public String displayName() {
        return "Global";
    }
}
