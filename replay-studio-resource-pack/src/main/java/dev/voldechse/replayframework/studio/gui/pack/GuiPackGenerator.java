package dev.voldechse.replayframework.studio.gui.pack;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import javax.imageio.ImageIO;

/**
 * Turns the images of a GUI into the font that draws them and the manifest the plugin reads.
 *
 * <p>The source folder holds {@code layout.properties} and the images it names:
 * <ul>
 *   <li>{@code namespace}, and {@code layouts}: the names of the layouts;</li>
 *   <li>{@code scale} (default 1): pixels per unit of the images, so that they can be drawn sharper
 *       than the 1 pixel per unit the client would otherwise stretch;</li>
 *   <li>per layout {@code <name>.panel} (an image file), {@code <name>.regions}
 *       ({@code name:x:width:line:lines}, comma separated; a line is 9 units),
 *       {@code <name>.buttonWidth} and {@code <name>.columns} of the buttons below the panel;</li>
 *   <li>{@code sprites}: images that rows draw, comma separated, without {@code .png};</li>
 *   <li>{@code buttons}: images of the labels of the client's buttons, each 16 high;</li>
 *   <li>{@code typefaces}: names of TrueType fonts, each with {@code <name>.file}, {@code .license},
 *       {@code .size} (units of the em), {@code .oversample} and {@code .shift} ({@code x,y}; positive
 *       y moves down). Their glyph widths go into the manifest, as the plugin must know how wide a text is.</li>
 * </ul>
 * Images larger than one glyph can be are cut into tiles, which the manifest lists so that
 * the plugin draws them back to back. The output holds the assets for the resource pack under
 * {@code pack/} and the manifest under {@code layout/}.
 */
public final class GuiPackGenerator {

    /** The client cannot draw a glyph larger than this many pixels; its font atlas is that large. */
    private static final int GLYPH_PIXELS = 256;
    private static final int LINE = 9;
    private static final int BUTTON_HEIGHT = 16;
    private static final int TEXT_ASCENT = 7;
    private static final int BUTTON_ASCENT = 11;
    private static final int FIRST_IMAGE = 0xE200;

    private GuiPackGenerator() {
    }

    public static void main(String[] arguments) throws IOException {
        if (arguments.length != 2) {
            throw new IllegalArgumentException("Usage: <source folder> <output folder>");
        }
        generate(Path.of(arguments[0]), Path.of(arguments[1]));
    }

    /** Generates the font and the manifest. */
    public static void generate(Path source, Path output) throws IOException {
        Properties layout = new Properties();
        try (InputStream input = Files.newInputStream(source.resolve("layout.properties"))) {
            layout.load(input);
        }
        String namespace = layout.getProperty("namespace");
        require(namespace != null && namespace.matches("[a-z0-9_.-]+"), "layout.properties needs a namespace");

        // image name -> ascent; the order is the order of the code points
        Map<String, Integer> images = new LinkedHashMap<>();
        List<String> layouts = list(layout.getProperty("layouts"));
        require(!layouts.isEmpty(), "layout.properties needs layouts");
        int scale = Integer.parseInt(layout.getProperty("scale", "1"));
        require(scale >= 1 && scale <= GLYPH_PIXELS, "scale must be between 1 and " + GLYPH_PIXELS);
        // Units a tile may have, and the tallest tile that is whole lines.
        int limit = GLYPH_PIXELS / scale;
        int tallTile = Math.max(1, limit / LINE) * LINE;
        for (String name : layouts) {
            String panel = layout.getProperty(name + ".panel");
            require(panel != null, "layout " + name + " needs a panel");
            images.put(strip(panel), TEXT_ASCENT);
        }
        list(layout.getProperty("sprites")).forEach(name -> images.put(name, TEXT_ASCENT));
        list(layout.getProperty("buttons")).forEach(name -> images.put(name, BUTTON_ASCENT));

        Path assets = output.resolve("pack/assets/" + namespace);
        Path textures = Files.createDirectories(assets.resolve("textures/font"));
        List<String> providers = new ArrayList<>();
        StringBuilder manifest = new StringBuilder();
        manifest.append("font=").append(namespace).append(":gui\n");
        int code = FIRST_IMAGE;
        for (Map.Entry<String, Integer> entry : images.entrySet()) {
            String name = entry.getKey();
            BufferedImage image = read(source.resolve(name + ".png"));
            require(image.getWidth() % scale == 0 && image.getHeight() % scale == 0,
                    name + " must be a multiple of " + scale + " pixels in both directions");
            int unitsWide = image.getWidth() / scale;
            int unitsHigh = image.getHeight() / scale;
            boolean button = entry.getValue() == BUTTON_ASCENT;
            require(!button || unitsHigh == BUTTON_HEIGHT, name + " must be " + BUTTON_HEIGHT + " high");
            int columns = (unitsWide + limit - 1) / limit;
            int rows = unitsHigh <= limit ? 1 : (unitsHigh + tallTile - 1) / tallTile;
            int tileWidth = (unitsWide + columns - 1) / columns;
            int tileHeight = rows == 1 ? unitsHigh : roundUp((unitsHigh + rows - 1) / rows, LINE);
            require(tileHeight <= limit, name + " is too tall");
            List<String> rowGlyphs = new ArrayList<>();
            for (int row = 0; row < rows; row++) {
                StringBuilder glyphs = new StringBuilder();
                for (int column = 0; column < columns; column++) {
                    int x = column * tileWidth;
                    int y = row * tileHeight;
                    int width = Math.min(tileWidth, unitsWide - x);
                    int height = Math.min(tileHeight, unitsHigh - y);
                    BufferedImage tile = image.getSubimage(x * scale, y * scale, width * scale, height * scale);
                    requireRightEdge(tile, name);
                    String file = name + (columns * rows == 1 ? "" : "_" + row + "_" + column) + ".png";
                    BufferedImage copy = new BufferedImage(width * scale, height * scale, BufferedImage.TYPE_INT_ARGB);
                    copy.getGraphics().drawImage(tile, 0, 0, null);
                    ImageIO.write(copy, "png", textures.resolve(file).toFile());
                    // A lower row of tiles hangs lower, so that all rows can be drawn on the first line of a panel.
                    providers.add(bitmap(namespace, file, entry.getValue() - row * tileHeight, height, escape(code)));
                    // Tiles advance one unit more than they are wide; the step back closes the seam.
                    glyphs.append(column > 0 ? escape(0xE120) : "").append(escape(code));
                    code++;
                }
                rowGlyphs.add(glyphs.toString());
            }
            manifest.append("image.").append(name).append('=').append(unitsWide).append(':')
                    .append(unitsHigh).append(':').append(tileHeight).append(':')
                    .append(String.join("|", rowGlyphs)).append('\n');
        }
        for (String name : layouts) {
            manifest.append("layout.").append(name).append(".panel=").append(strip(layout.getProperty(name + ".panel")))
                    .append('\n');
            manifest.append("layout.").append(name).append(".regions=").append(require(layout, name + ".regions"))
                    .append('\n');
            manifest.append("layout.").append(name).append(".buttonWidth=")
                    .append(require(layout, name + ".buttonWidth")).append('\n');
            manifest.append("layout.").append(name).append(".columns=")
                    .append(layout.getProperty(name + ".columns", "1")).append('\n');
        }
        for (String name : list(layout.getProperty("typefaces"))) {
            typeface(source, assets, output, namespace, layout, name, manifest);
        }
        providers.addAll(fillers(namespace, textures));
        List<String> advances = new ArrayList<>();
        for (int bit = 0; bit < 10; bit++) {
            advances.add('"' + escape(0xE100 + bit) + "\": " + (1 << bit));
            advances.add('"' + escape(0xE120 + bit) + "\": " + -(1 << bit));
        }
        providers.add("{\"type\": \"space\", \"advances\": {" + String.join(", ", advances) + "}}");
        Files.writeString(Files.createDirectories(assets.resolve("font")).resolve("gui.json"),
                "{\"providers\": [\n  " + String.join(",\n  ", providers) + "\n]}\n", StandardCharsets.UTF_8);
        Files.writeString(Files.createDirectories(output.resolve("layout")).resolve("gui-layout.properties"),
                manifest, StandardCharsets.US_ASCII);
    }

    /** Copies a TrueType font into the pack and writes its font and the widths of its glyphs. */
    private static void typeface(Path source, Path assets, Path output, String namespace, Properties layout,
            String name, StringBuilder manifest) throws IOException {
        Path file = source.resolve(require(layout, name + ".file"));
        double size = Double.parseDouble(require(layout, name + ".size"));
        double oversample = Double.parseDouble(layout.getProperty(name + ".oversample", "4"));
        String[] shift = layout.getProperty(name + ".shift", "0,0").split(",");
        String packFile = name + ".ttf";
        Path fonts = Files.createDirectories(assets.resolve("font"));
        Files.copy(file, fonts.resolve(packFile), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        Path license = source.resolve(require(layout, name + ".license"));
        Files.copy(license, Files.createDirectories(output.resolve("pack/licenses")).resolve(name + ".txt"),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        Files.writeString(fonts.resolve(name + ".json"), "{\"providers\": [{\"type\": \"ttf\", \"file\": \""
                + namespace + ':' + packFile + "\", \"size\": " + size + ", \"oversample\": " + oversample
                + ", \"shift\": [" + shift[0].trim() + ", " + shift[1].trim() + "]}]}" + (char) 10, StandardCharsets.UTF_8);
        // The same measure the client uses: an em of `size` units, no kerning.
        System.setProperty("java.awt.headless", "true");
        java.awt.Font font;
        try {
            font = java.awt.Font.createFont(java.awt.Font.TRUETYPE_FONT, file.toFile()).deriveFont((float) size);
        } catch (java.awt.FontFormatException failure) {
            throw new IllegalArgumentException("Not a TrueType font: " + file, failure);
        }
        java.awt.font.FontRenderContext context = new java.awt.font.FontRenderContext(null, true, true);
        List<String> advances = new ArrayList<>();
        for (int character = 0x20; character <= 0xFF; character++) {
            if (character > 0x7E && character < 0xA0 || !font.canDisplay(character)) {
                continue;
            }
            double advance = font.createGlyphVector(context, new String(Character.toChars(character)))
                    .getGlyphMetrics(0).getAdvanceX();
            advances.add(Integer.toHexString(character) + '=' + String.format(java.util.Locale.ROOT, "%.3f", advance));
        }
        manifest.append("typeface.").append(name).append('=').append(namespace).append(':').append(name)
                .append(':').append(String.join(",", advances)).append((char) 10);
    }

    /** Invisible glyphs of 1, 2, 4 ... 128 units, which the client lets players click, unlike spaces. */
    private static List<String> fillers(String namespace, Path textures) throws IOException {
        List<String> providers = new ArrayList<>();
        for (int bit = 0; bit < 8; bit++) {
            BufferedImage filler = new BufferedImage(1 << bit, BUTTON_HEIGHT, BufferedImage.TYPE_INT_ARGB);
            for (int x = 0; x < filler.getWidth(); x++) {
                for (int y = 0; y < BUTTON_HEIGHT; y++) {
                    // Alpha 1: invisible to the eye.
                    filler.setRGB(x, y, 0x01000000);
                }
            }
            ImageIO.write(filler, "png", textures.resolve("fill" + bit + ".png").toFile());
            providers.add(bitmap(namespace, "fill" + bit + ".png", BUTTON_ASCENT, BUTTON_HEIGHT, escape(0xE010 + bit)));
        }
        return providers;
    }

    /** The client takes a glyph's width from its last column that is not fully transparent. */
    private static void requireRightEdge(BufferedImage image, String name) {
        int column = image.getWidth() - 1;
        for (int y = 0; y < image.getHeight(); y++) {
            if (image.getRGB(column, y) >>> 24 != 0) {
                return;
            }
        }
        throw new IllegalArgumentException(name + " must not be fully transparent in the last column of a tile");
    }

    private static BufferedImage read(Path file) throws IOException {
        require(Files.isRegularFile(file), "Missing image: " + file);
        BufferedImage image = ImageIO.read(file.toFile());
        require(image != null, "Not an image: " + file);
        return image;
    }

    private static String bitmap(String namespace, String file, int ascent, int height, String character) {
        return "{\"type\": \"bitmap\", \"file\": \"" + namespace + ":font/" + file + "\", \"ascent\": " + ascent
                + ", \"height\": " + height + ", \"chars\": [\"" + character + "\"]}";
    }

    /** The character as the six ASCII characters that JSON and properties files both read. */
    private static String escape(int character) {
        return String.format("\\u%04X", character);
    }

    private static List<String> list(String value) {
        List<String> out = new ArrayList<>();
        if (value != null) {
            for (String entry : value.split(",")) {
                if (!entry.isBlank()) {
                    out.add(entry.trim());
                }
            }
        }
        return out;
    }

    private static String strip(String file) {
        return file.endsWith(".png") ? file.substring(0, file.length() - 4) : file;
    }

    private static int roundUp(int value, int step) {
        return (value + step - 1) / step * step;
    }

    private static String require(Properties values, String name) {
        String value = values.getProperty(name);
        require(value != null, "layout.properties needs " + name);
        return value;
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalArgumentException(message);
        }
    }
}
