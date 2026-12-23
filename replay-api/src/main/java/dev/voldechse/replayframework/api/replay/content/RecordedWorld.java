package dev.voldechse.replayframework.api.replay.content;

import java.util.Objects;
import net.kyori.adventure.key.Key;
import org.bukkit.World;

/**
 * A world of a replay and the dimension it was recorded in. A viewer watches a
 * recorded world in a live world of the same height: a client applies chunks
 * with the height of its own dimension, so a viewer in a world of another
 * height loses its connection.
 *
 * @param key the world's key in the replay
 * @param dimensionType the recorded dimension type, such as {@code minecraft:the_nether}
 * @param minY the lowest block Y of the recorded dimension
 * @param height the number of blocks from the lowest to the highest
 */
public record RecordedWorld(Key key, String dimensionType, int minY, int height) {

    /** Validates the values. */
    public RecordedWorld {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(dimensionType, "dimensionType");
        if (height <= 0) {
            throw new IllegalArgumentException("height must be positive");
        }
    }

    /**
     * Whether a viewer in the world can watch this recorded world.
     *
     * @param viewerWorld a live world
     * @return true when its build limits equal the recorded ones
     */
    public boolean fits(World viewerWorld) {
        Objects.requireNonNull(viewerWorld, "viewerWorld");
        return viewerWorld.getMinHeight() == minY
                && viewerWorld.getMaxHeight() - viewerWorld.getMinHeight() == height;
    }

    /**
     * {@return why a world does not fit, for error messages}
     *
     * @param viewerWorld the world that should show this one
     */
    public String describeMismatch(World viewerWorld) {
        Objects.requireNonNull(viewerWorld, "viewerWorld");
        return "world " + viewerWorld.getName() + " (y " + viewerWorld.getMinHeight() + ".."
                + (viewerWorld.getMaxHeight() - 1) + ") cannot show the recorded world " + key.asString()
                + " (" + dimensionType + ", y " + minY + ".." + (minY + height - 1) + ")";
    }
}
