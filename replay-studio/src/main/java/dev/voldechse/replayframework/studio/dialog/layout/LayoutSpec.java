package dev.voldechse.replayframework.studio.dialog.layout;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Properties;
import net.kyori.adventure.key.Key;

/**
 * The measures of a generated pack, read from the file the pack generator writes, so the code and
 * the images cannot disagree.
 *
 * @param font font of the images and the spacing glyphs
 * @param panelWidth width of the panel image
 * @param panelHeight height of the panel image
 * @param panel the glyphs that make up the panel
 * @param closeWidth width of the image of the close button
 * @param close the glyphs that make up that image
 * @param regions the areas that hold rows, from left to right
 */
public record LayoutSpec(Key font, int panelWidth, int panelHeight, String panel, int closeWidth, String close,
        List<Region> regions) {

    /**
     * An area of the panel.
     *
     * @param name how screens address it
     * @param x left edge of its rows, from the panel's left edge
     * @param width width of its rows
     * @param marker the glyph that marks a selected row
     */
    public record Region(String name, int x, int width, char marker) {
    }

    public LayoutSpec {
        regions = List.copyOf(regions);
    }

    /** Reads the {@code dialog-layout.properties} of the pack generator. */
    public static LayoutSpec load(InputStream manifest) {
        Objects.requireNonNull(manifest, "the layout manifest is missing");
        Properties values = new Properties();
        try (manifest) {
            values.load(manifest);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
        List<Region> regions = Arrays.stream(value(values, "regions").split(","))
                .map(entry -> entry.split(":"))
                .map(part -> new Region(part[0], Integer.parseInt(part[1]), Integer.parseInt(part[2]),
                        (char) Integer.parseInt(part[3])))
                .toList();
        return new LayoutSpec(Key.key(value(values, "font")),
                Integer.parseInt(value(values, "panelWidth")), Integer.parseInt(value(values, "panelHeight")),
                value(values, "panel"),
                Integer.parseInt(value(values, "closeWidth")), value(values, "close"), regions);
    }

    private static String value(Properties values, String name) {
        return Objects.requireNonNull(values.getProperty(name), name);
    }

    /** Rows of each region, including the header row. A row is two lines of 9 units. */
    public int rows() {
        return panelHeight / 18 - 1;
    }
}
