package dev.voldechse.replayframework.studio.gui.layout;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import net.kyori.adventure.key.Key;

/**
 * The measures of a generated pack, read from the manifest its generator writes, so that the code
 * and the images cannot disagree.
 *
 * @param font the font of all images and of the spacing glyphs
 * @param layouts the layouts by name
 * @param images the images by name
 * @param typefaces the TrueType fonts by the font they are set as
 */
public record Layouts(Key font, Map<String, Layout> layouts, Map<String, Image> images,
        Map<Key, Typeface> typefaces) {

    /**
     * A background with the areas that hold rows, and the buttons below it.
     *
     * @param name how screens address it
     * @param panel the image drawn behind the rows
     * @param regions the areas that hold rows
     * @param buttonWidth width of a button below the panel, as the images of the buttons are wide
     * @param columns number of buttons next to each other below the panel
     */
    public record Layout(String name, Image panel, List<Region> regions, int buttonWidth, int columns) {

        public Layout {
            regions = List.copyOf(regions);
        }

        /** The lines of 9 units the panel has. */
        public int lines() {
            return panel.height() / LINE;
        }
    }

    /**
     * An area of a panel.
     *
     * @param name how screens address it
     * @param x left edge of its rows, from the panel's left edge
     * @param width width of its rows
     * @param line its first line
     * @param lines number of its lines
     */
    public record Region(String name, int x, int width, int line, int lines) {
    }

    /**
     * An image of the pack.
     *
     * @param name its name
     * @param width its width
     * @param height its height
     * @param tileHeight height of the rows of glyphs it is cut into
     * @param rows the glyphs of each row of tiles, the seams between them closed
     */
    public record Image(String name, int width, int height, int tileHeight, List<String> rows) {

        public Image {
            rows = List.copyOf(rows);
        }
    }

    /** Units of a line. */
    public static final int LINE = 9;

    /** The pack holds rules of 1, 2, 4 ... 2^(RULE_BITS - 1) units, named rule0, rule1 ... */
    public static final int RULE_BITS = 9;

    /** Bars of any width are put together from two ends and fills of 2^k units, up to this many bits. */
    public static final int BAR_BITS = 9;

    public Layouts {
        layouts = Map.copyOf(layouts);
        images = Map.copyOf(images);
        typefaces = Map.copyOf(typefaces);
    }

    public Layout layout(String name) {
        Layout layout = layouts.get(name);
        if (layout == null) {
            throw new IllegalArgumentException("No layout " + name + "; the pack has " + layouts.keySet());
        }
        return layout;
    }

    public Image image(String name) {
        Image image = images.get(name);
        if (image == null) {
            throw new IllegalArgumentException("No image " + name);
        }
        return image;
    }

    /** Reads the {@code gui-layout.properties} of the pack generator. */
    public static Layouts load(InputStream manifest) {
        Objects.requireNonNull(manifest, "the layout manifest is missing");
        Properties values = new Properties();
        try (manifest) {
            values.load(manifest);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
        Map<String, Image> images = new HashMap<>();
        for (String key : values.stringPropertyNames()) {
            if (key.startsWith("image.")) {
                String name = key.substring("image.".length());
                String[] part = values.getProperty(key).split(":", 4);
                images.put(name, new Image(name, Integer.parseInt(part[0]), Integer.parseInt(part[1]),
                        Integer.parseInt(part[2]), List.of(part[3].split("\\|"))));
            }
        }
        Map<String, Layout> layouts = new HashMap<>();
        for (String key : values.stringPropertyNames()) {
            if (key.startsWith("layout.") && key.endsWith(".panel")) {
                String name = key.substring("layout.".length(), key.length() - ".panel".length());
                String prefix = "layout." + name + ".";
                List<Region> regions = Arrays.stream(require(values, prefix + "regions").split(","))
                        .map(entry -> entry.split(":"))
                        .map(part -> new Region(part[0], Integer.parseInt(part[1]), Integer.parseInt(part[2]),
                                Integer.parseInt(part[3]), Integer.parseInt(part[4])))
                        .toList();
                Image panel = images.get(require(values, key));
                layouts.put(name, new Layout(name, Objects.requireNonNull(panel, "panel of " + name), regions,
                        Integer.parseInt(require(values, prefix + "buttonWidth")),
                        Integer.parseInt(require(values, prefix + "columns"))));
            }
        }
        Map<Key, Typeface> typefaces = new HashMap<>();
        for (String key : values.stringPropertyNames()) {
            if (key.startsWith("typeface.")) {
                String[] part = values.getProperty(key).split(":", 3);
                Key font = Key.key(part[0], part[1]);
                Map<Integer, Double> advances = new HashMap<>();
                for (String entry : part[2].split(",")) {
                    String[] pair = entry.split("=");
                    advances.put(Integer.parseInt(pair[0], 16), Double.parseDouble(pair[1]));
                }
                typefaces.put(font, new Typeface(font, advances));
            }
        }
        return new Layouts(Key.key(require(values, "font")), layouts, images, typefaces);
    }

    private static String require(Properties values, String name) {
        return Objects.requireNonNull(values.getProperty(name), name);
    }
}
