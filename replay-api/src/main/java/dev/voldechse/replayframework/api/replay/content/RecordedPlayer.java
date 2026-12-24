package dev.voldechse.replayframework.api.replay.content;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import net.kyori.adventure.key.Key;

/**
 * A player of a replay at one position.
 *
 * @param id the player's profile ID
 * @param name the player's name as the recording knows it
 * @param location where the player is in the replay, empty while the player
 *                 is not part of the scene, for example after logging out
 */
public record RecordedPlayer(UUID id, String name, Optional<Location> location) {

    /** Validates that every part is present. */
    public RecordedPlayer {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(location, "location");
    }

    /** {@return whether the player is part of the scene at the position} */
    public boolean inScene() {
        return location.isPresent();
    }

    /**
     * A position in a recorded world.
     *
     * @param world the recorded world
     * @param x block-space X
     * @param y block-space Y
     * @param z block-space Z
     * @param yaw horizontal rotation in degrees
     * @param pitch vertical rotation in degrees
     */
    public record Location(Key world, double x, double y, double z, float yaw, float pitch) {

        /** Validates that the world is present and the numbers are finite. */
        public Location {
            Objects.requireNonNull(world, "world");
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)
                    || !Float.isFinite(yaw) || !Float.isFinite(pitch)) {
                throw new IllegalArgumentException("recorded location must be finite");
            }
        }
    }
}
