package dev.voldechse.replayframework.studio.dialog.pack;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import javax.imageio.ImageIO;

/**
 * Generates the font of a dialog layout from its images.
 *
 * <p>The source folder holds {@code panel.png}, {@code close_button.png}, one marker image per
 * region and {@code layout.properties}: {@code namespace}, {@code padding}, {@code regions} (names
 * separated by commas) and for each of them {@code <name>.x}, {@code <name>.width} and
 * {@code <name>.marker}. The output holds the assets to put into the resource pack under {@code pack/}
 * and the manifest the plugin loads under {@code layout/}.
 */
public final class DialogPackGenerator {

    private static final int GLYPH_LIMIT = 256;
    private static final int DIALOG_LIMIT = 371;
    private static final int BAR_HEIGHT = 16;

    private DialogPackGenerator() {
    }

    public static void main(String[] arguments) throws IOException {
        if (arguments.length != 2) {
            throw new IllegalArgumentException("Usage: <source folder> <output folder>");
        }
        generate(Path.of(arguments[0]), Path.of(arguments[1]));
    }

    public static void generate(Path source, Path output) throws IOException {
        Properties layout = new Properties();
        try (InputStream input = Files.newInputStream(source.resolve("layout.properties"))) {
            layout.load(input);
        }
        String namespace = layout.getProperty("namespace");
        require(namespace != null && namespace.matches("[a-z0-9_.-]+"), "layout.properties needs a namespace");
        int padding = number(layout, "padding");

        BufferedImage panel = read(source.resolve("panel.png"));
        int width = panel.getWidth();
        int height = panel.getHeight();
        require(width <= DIALOG_LIMIT, "panel.png is wider than a dialog: " + width);
        require(height <= GLYPH_LIMIT && height % 18 == 0, "panel.png needs a height of rows of 18, up to 256");
        int parts = width > GLYPH_LIMIT ? 2 : 1;
        require(width % parts == 0, "panel.png is split in two, so its width must be even");
        for (int part = 1; part <= parts; part++) {
            requireRightEdge(panel, part * width / parts - 1, "panel.png");
        }
        String names = layout.getProperty("regions");
        require(names != null && !names.isBlank(), "layout.properties needs regions");
        List<String> regions = new ArrayList<>();
        List<String> markers = new ArrayList<>();
        int end = 0;
        for (String name : names.split(",")) {
            String region = name.trim();
            int x = number(layout, region + ".x");
            int regionWidth = number(layout, region + ".width");
            require(x >= end && x + regionWidth <= width,
                    "Region " + region + " must lie in the panel, right of the one before it");
            end = x + regionWidth;
            String marker = layout.getProperty(region + ".marker");
            require(marker != null, "layout.properties needs " + region + ".marker");
            bar(source, marker, regionWidth - 2 * padding);
            if (!markers.contains(marker)) {
                markers.add(marker);
            }
            // name, left edge of the rows, their width and the marker's code point
            regions.add(region + ":" + (x + padding) + ":" + (regionWidth - 2 * padding) + ":"
                    + (0xE040 + markers.indexOf(marker)));
        }

        BufferedImage close = read(source.resolve("close_button.png"));
        require(close.getWidth() <= width && close.getHeight() == BAR_HEIGHT,
                "close_button.png must be at most as wide as the panel and " + BAR_HEIGHT + " high");
        int closeParts = close.getWidth() > GLYPH_LIMIT ? 2 : 1;
        require(close.getWidth() % closeParts == 0, "close_button.png is split in two, so its width must be even");
        for (int part = 1; part <= closeParts; part++) {
            requireRightEdge(close, part * close.getWidth() / closeParts - 1, "close_button.png");
        }

        Path assets = output.resolve("pack/assets/" + namespace);
        Path textures = Files.createDirectories(assets.resolve("textures/font"));
        List<String> images = new ArrayList<>(markers);
        images.add("panel.png");
        images.add("close_button.png");
        for (String name : images) {
            Files.copy(source.resolve(name), textures.resolve(name), StandardCopyOption.REPLACE_EXISTING);
        }

        // Code points shared with the layout code of paper-dialogs.
        List<String> providers = new ArrayList<>();
        providers.add(bitmap(namespace, "panel.png", 7, height, parts == 1 ? escape(0xE000) : escape(0xE000) + escape(0xE001)));
        for (int i = 0; i < markers.size(); i++) {
            providers.add(bitmap(namespace, markers.get(i), 11, BAR_HEIGHT, escape(0xE040 + i)));
        }
        providers.add(bitmap(namespace, "close_button.png", 11, BAR_HEIGHT,
                closeParts == 1 ? escape(0xE004) : escape(0xE004) + escape(0xE005)));
        for (int bit = 0; bit < 8; bit++) {
            // Alpha 1: invisible, but a glyph the client lets players click.
            BufferedImage filler = new BufferedImage(1 << bit, BAR_HEIGHT, BufferedImage.TYPE_INT_ARGB);
            for (int x = 0; x < filler.getWidth(); x++) {
                for (int y = 0; y < BAR_HEIGHT; y++) {
                    filler.setRGB(x, y, 0x01000000);
                }
            }
            ImageIO.write(filler, "png", textures.resolve("fill" + bit + ".png").toFile());
            providers.add(bitmap(namespace, "fill" + bit + ".png", 11, BAR_HEIGHT, escape(0xE010 + bit)));
        }
        List<String> advances = new ArrayList<>();
        for (int bit = 0; bit < 10; bit++) {
            advances.add('"' + escape(0xE100 + bit) + "\": " + (1 << bit));
            advances.add('"' + escape(0xE120 + bit) + "\": " + -(1 << bit));
        }
        providers.add("{\"type\": \"space\", \"advances\": {" + String.join(", ", advances) + "}}");
        Path font = Files.createDirectories(assets.resolve("font")).resolve("dialog.json");
        Files.writeString(font, "{\"providers\": [\n  " + String.join(",\n  ", providers) + "\n]}\n",
                StandardCharsets.UTF_8);

        // A bitmap glyph advances one unit more than its width; -1 closes the seam.
        String glyphs = parts == 1 ? escape(0xE000) : escape(0xE000) + escape(0xE120) + escape(0xE001);
        String closeGlyphs = closeParts == 1 ? escape(0xE004) : escape(0xE004) + escape(0xE120) + escape(0xE005);
        Path manifest = Files.createDirectories(output.resolve("layout")).resolve("dialog-layout.properties");
        Files.writeString(manifest, "font=" + namespace + ":dialog\n"
                + "panelWidth=" + width + "\npanelHeight=" + height
                + "\ncloseWidth=" + close.getWidth() + "\nclose=" + closeGlyphs + "\nregions=" + String.join(",", regions) + "\npanel=" + glyphs + "\n", StandardCharsets.US_ASCII);
    }

    private static void bar(Path source, String name, int width) throws IOException {
        BufferedImage bar = read(source.resolve(name));
        require(bar.getWidth() == width && bar.getHeight() == BAR_HEIGHT,
                name + " must be " + width + "x" + BAR_HEIGHT);
        requireRightEdge(bar, width - 1, name);
    }

    /** The client takes a glyph's width from its last column that is not fully transparent. */
    private static void requireRightEdge(BufferedImage image, int column, String name) {
        for (int y = 0; y < image.getHeight(); y++) {
            if (image.getRGB(column, y) >>> 24 != 0) {
                return;
            }
        }
        throw new IllegalArgumentException(name + " must not be fully transparent in column " + column);
    }

    private static BufferedImage read(Path file) throws IOException {
        require(Files.isRegularFile(file), "Missing image: " + file);
        BufferedImage image = ImageIO.read(file.toFile());
        require(image != null, "Not an image: " + file);
        return image;
    }

    private static String bitmap(String namespace, String file, int ascent, int height, String characters) {
        return "{\"type\": \"bitmap\", \"file\": \"" + namespace + ":font/" + file + "\", \"ascent\": " + ascent
                + ", \"height\": " + height + ", \"chars\": [\"" + characters + "\"]}";
    }

    /** The character as the six ASCII characters JSON and properties files both read. */
    private static String escape(int character) {
        return String.format("\\u%04X", character);
    }

    private static int number(Properties layout, String name) {
        String value = layout.getProperty(name);
        require(value != null, "layout.properties needs " + name);
        return Integer.parseInt(value.trim());
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalArgumentException(message);
        }
    }
}
