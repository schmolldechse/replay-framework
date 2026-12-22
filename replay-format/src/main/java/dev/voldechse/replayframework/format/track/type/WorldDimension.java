package dev.voldechse.replayframework.format.track.type;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * The dimension a recorded world was in: what a playback client must have in
 * common with the world it watches in. A client applies chunks with the
 * height of its own dimension, so a viewer in a world of another height
 * loses its connection.
 *
 * @param type the dimension type, such as {@code minecraft:the_nether}
 * @param minY the lowest block Y of the dimension
 * @param height the number of blocks from the lowest to the highest
 */
public record WorldDimension(String type, int minY, int height) {

    private static final Pattern TYPE = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");
    private static final int SECTION = 16;

    /** Validates the dimension type and that the height is a whole number of chunk sections. */
    public WorldDimension {
        Objects.requireNonNull(type, "type");
        if (!TYPE.matcher(type).matches()) {
            throw new IllegalArgumentException("dimension type is not an identifier");
        }
        if (height <= 0 || height % SECTION != 0) {
            throw new IllegalArgumentException("dimension height must be a positive multiple of 16");
        }
        if (minY % SECTION != 0) {
            throw new IllegalArgumentException("dimension minY must be a multiple of 16");
        }
    }

    /**
     * Whether a client in a world of the other dimension can apply the chunks
     * of this one. The wire format of a chunk depends on the section count and
     * the build limits.
     *
     * @param other the dimension of the viewer's world
     * @return true when minY and height are equal
     */
    public boolean compatibleWith(WorldDimension other) {
        Objects.requireNonNull(other, "other");
        return minY == other.minY && height == other.height;
    }

    @Override
    public String toString() {
        return type + " (y " + minY + ".." + (minY + height - 1) + ")";
    }
}
