package dev.voldechse.replayframework.adapter.playback.scene;

import java.util.Objects;

/**
 * Where a viewer can be placed to see something of the replay.
 *
 * @param kind what is there
 * @param world the namespaced key of the recorded world
 */
public record ObserverAnchor(Kind kind, String world, double x, double y, double z, float yaw, float pitch) {

    /** Validates that the position is finite. */
    public ObserverAnchor {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(world, "world");
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)
                || !Float.isFinite(yaw) || !Float.isFinite(pitch)) {
            throw new IllegalArgumentException("observer anchor must be finite");
        }
    }

    /** What is at an anchor, the best one first. */
    public enum Kind {
        PLAYER,
        ENTITY
    }
}
