package dev.voldechse.replayframework.api.playback;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import org.bukkit.Location;
import org.bukkit.World;

/** Selects the viewer's world and optionally an exact observer location. */
public sealed interface ObserverPlacement
        permits ObserverPlacement.Automatic, ObserverPlacement.Fixed {

    /**
     * Uses a replay-derived position in the viewer world the supplier returns
     * for the recorded world the playback shows first.
     *
     * @param worlds names the viewer world of a recorded world
     * @return the placement
     */
    static ObserverPlacement automatic(ViewerWorlds worlds) {
        return new Automatic(worlds);
    }

    /**
     * Uses a replay-derived position in one world. The playback shows the
     * recorded world of the best position and fails before it sends anything
     * when the world's dimension does not fit that recorded world.
     *
     * @param targetWorld the viewer world
     * @return the placement
     */
    static ObserverPlacement automatic(World targetWorld) {
        Objects.requireNonNull(targetWorld, "targetWorld");
        return new Automatic(recorded -> CompletableFuture.completedFuture(targetWorld));
    }

    /**
     * Uses an exact developer-supplied location after safety validation.
     *
     * @param target where the viewer is placed
     * @return the placement
     */
    static ObserverPlacement fixed(Location target) {
        return new Fixed(target);
    }

    /**
     * Automatic replay-anchor placement in the world the supplier returns.
     *
     * @param worlds names the viewer world of a recorded world
     */
    record Automatic(ViewerWorlds worlds) implements ObserverPlacement {
        /** Validates that a supplier is present. */
        public Automatic {
            Objects.requireNonNull(worlds, "worlds");
        }
    }

    /** Exact placement with defensive handling of Bukkit's mutable location. */
    final class Fixed implements ObserverPlacement {
        private final Location target;

        private Fixed(Location target) {
            this.target = validate(Objects.requireNonNull(target, "target").clone());
        }

        /** {@return a copy of the location} */
        public Location target() {
            return target.clone();
        }

        private static Location validate(Location value) {
            if (!value.isWorldLoaded() || value.getWorld() == null) {
                throw new IllegalArgumentException("observer target world must be loaded");
            }
            value.checkFinite();
            if (!Float.isFinite(value.getYaw()) || !Float.isFinite(value.getPitch())) {
                throw new IllegalArgumentException("observer target rotation must be finite");
            }
            return value;
        }
    }
}
