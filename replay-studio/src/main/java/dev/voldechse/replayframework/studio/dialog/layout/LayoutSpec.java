package dev.voldechse.replayframework.studio.dialog.layout;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Objects;
import java.util.Properties;
import net.kyori.adventure.key.Key;

/**
 * The measures of a generated pack, read from the file the pack generator writes, so the code and
 * the images cannot disagree.
 *
 * @param font font of the panel, the bars and the spacing glyphs
 * @param panelWidth width of the panel image
 * @param panelHeight height of the panel image
 * @param menuWidth width of the left part of the panel
 * @param gap space between the two parts
 * @param padding space between a part's edge and its rows
 * @param closeWidth width of the image of the close button
 * @param close the glyphs that make up that image
 * @param panel the glyphs that make up the panel
 */
public record LayoutSpec(Key font, int panelWidth, int panelHeight, int menuWidth, int gap, int padding,
        int closeWidth, String close, String panel) {

    /** Reads the {@code dialog-layout.properties} of the pack generator. */
    public static LayoutSpec load(InputStream manifest) {
        Objects.requireNonNull(manifest, "the layout manifest is missing");
        Properties values = new Properties();
        try (manifest) {
            values.load(manifest);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
        return new LayoutSpec(Key.key(values.getProperty("font")),
                number(values, "panelWidth"), number(values, "panelHeight"),
                number(values, "menuWidth"), number(values, "gap"), number(values, "padding"),
                number(values, "closeWidth"),
                Objects.requireNonNull(values.getProperty("close"), "close"),
                Objects.requireNonNull(values.getProperty("panel"), "panel"));
    }

    private static int number(Properties values, String name) {
        return Integer.parseInt(Objects.requireNonNull(values.getProperty(name), name));
    }

    /** Width of a menu row. */
    public int menuRowWidth() {
        return menuWidth - 2 * padding;
    }

    /** Width of a content row. */
    public int contentRowWidth() {
        return panelWidth - menuWidth - gap - 2 * padding;
    }

    /** Rows of each side, including the header row. A row is two lines of 9 units. */
    public int rows() {
        return panelHeight / 18 - 1;
    }
}
