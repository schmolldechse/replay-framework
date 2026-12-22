package dev.voldechse.replayframework.format.track;

import java.util.Objects;

/**
 * What identifies a track within its replay, whatever its ID is. A replay
 * holds at most one track per key.
 *
 * @param type the type of the track
 * @param name what distinguishes the track from others of its type, such as
 *             its world; empty when there is only one
 */
public record TrackKey(TrackType<?> type, String name) {

    /** Validates that both parts are present. */
    public TrackKey {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(name, "name");
    }

    @Override
    public String toString() {
        return name.isEmpty() ? type.id() : type.id() + "[" + name + "]";
    }
}
