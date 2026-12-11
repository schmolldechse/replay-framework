package dev.voldechse.replayframework.studio.pack;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;

/**
 * Turns what {@code art/render.ts} produced ({@code generated/pack.json} and the images next to it)
 * into the pack's fonts and the manifest the plugin reads.
 *
 * <p>Output: {@code pack/} holds the assets for the resource pack ({@code font/gui.json} with
 * every image cut into glyphs plus the spacing glyphs, one font per typeface, the licenses);
 * {@code layout/gui-layout.properties} holds the manifest.
 */
public final class PackGenerator {

    private PackGenerator() {
    }

    public static void main(String[] arguments) throws IOException {
        if (arguments.length != 2) {
            throw new IllegalArgumentException("Usage: <pack.json> <output folder>");
        }
        generate(Path.of(arguments[0]), Path.of(arguments[1]));
    }

    public static void generate(Path manifestFile, Path output) throws IOException {
        PackManifest manifest = PackManifest.read(manifestFile);
        Path source = manifestFile.toAbsolutePath().getParent();
        String namespace = manifest.namespace();
        Path assets = output.resolve("pack/assets/" + namespace);
        Path textures = Files.createDirectories(assets.resolve("textures/font"));

        FontFile gui = new FontFile();
        LayoutManifest layout = new LayoutManifest(namespace + ":gui");
        int code = Glyphs.FIRST_IMAGE;
        for (PackManifest.Image image : manifest.images()) {
            code = image(manifest, source, textures, image, code, gui, layout);
        }
        manifest.layouts().forEach(layout::layout);
        spacing(textures, namespace, gui);
        gui.write(assets.resolve("font/gui.json"));

        for (PackManifest.Typeface typeface : manifest.typefaces()) {
            Path file = source.resolve(typeface.file());
            Files.createDirectories(assets.resolve("font"));
            Files.copy(file, assets.resolve("font/" + typeface.name() + ".ttf"), StandardCopyOption.REPLACE_EXISTING);
            Files.copy(source.resolve(typeface.license()),
                    Files.createDirectories(output.resolve("pack/licenses")).resolve(typeface.name() + ".txt"),
                    StandardCopyOption.REPLACE_EXISTING);
            new FontFile().ttf(namespace + ":" + typeface.name() + ".ttf", typeface.size(), typeface.oversample(),
                    typeface.shift()).write(assets.resolve("font/" + typeface.name() + ".json"));
            layout.typeface(typeface.name(), namespace + ":" + typeface.name(),
                    TypefaceMetrics.advances(file, typeface.size()));
        }
        layout.write(output.resolve("layout/gui-layout.properties"));
    }

    /** Cuts one image into glyphs; returns the next free code point. */
    private static int image(PackManifest manifest, Path source, Path textures, PackManifest.Image image, int code,
            FontFile font, LayoutManifest layout) throws IOException {
        BufferedImage pixels = read(source.resolve(image.name() + ".png"));
        int scale = image.scale(manifest.scale());
        PackManifest.require(pixels.getWidth() == image.width() * scale
                && pixels.getHeight() == image.height() * scale,
                image.name() + ".png does not have the size pack.json declares; run bun run render");
        ImageTiler.Tiled tiled = ImageTiler.cut(image.name(), pixels, scale);
        int ascent = switch (image.kind()) {
            case BUTTON -> Glyphs.BUTTON_ASCENT;
            case OVERLAY -> Glyphs.OVERLAY_ASCENT;
            case SPINNER -> Glyphs.SPINNER_ASCENT;
            default -> Glyphs.TEXT_ASCENT;
        };
        boolean single = tiled.count() == 1;
        List<String> rows = new ArrayList<>();
        for (List<ImageTiler.Tile> row : tiled.rows()) {
            StringBuilder glyphs = new StringBuilder();
            for (ImageTiler.Tile tile : row) {
                String file = image.name() + (single ? "" : "_" + tile.row() + "_" + tile.column()) + ".png";
                ImageIO.write(tile.pixels(), "png", textures.resolve(file).toFile());
                // A lower row hangs lower, so that every row can be drawn from the first line of a panel.
                font.bitmap(manifest.namespace() + ":font/" + file, ascent - tile.y(),
                        tile.pixels().getHeight() / scale, code);
                // A glyph advances one unit more than it is wide; stepping back closes the seam.
                glyphs.append(tile.column() > 0 ? Glyphs.escape(Glyphs.BACK) : "").append(Glyphs.escape(code));
                code++;
            }
            rows.add(glyphs.toString());
        }
        layout.image(image.name(), tiled.width(), tiled.height(), tiled.tileHeight(), rows);
        return code;
    }

    /** Invisible glyphs a player can click, and spaces forward and back, each in powers of two. */
    private static void spacing(Path textures, String namespace, FontFile font) throws IOException {
        for (int bit = 0; bit < 8; bit++) {
            BufferedImage filler = new BufferedImage(1 << bit, Glyphs.BUTTON_HEIGHT, BufferedImage.TYPE_INT_ARGB);
            for (int x = 0; x < filler.getWidth(); x++) {
                for (int y = 0; y < filler.getHeight(); y++) {
                    filler.setRGB(x, y, 0x01000000); // alpha 1: invisible to the eye, but clickable
                }
            }
            ImageIO.write(filler, "png", textures.resolve("fill" + bit + ".png").toFile());
            font.bitmap(namespace + ":font/fill" + bit + ".png", Glyphs.BUTTON_ASCENT, Glyphs.BUTTON_HEIGHT,
                    Glyphs.FILL + bit);
        }
        Map<Integer, Double> advances = new LinkedHashMap<>();
        for (int bit = 0; bit < 10; bit++) {
            advances.put(Glyphs.FORWARD + bit, (double) (1 << bit));
            advances.put(Glyphs.BACK + bit, (double) -(1 << bit));
        }
        font.space(advances);
    }

    private static BufferedImage read(Path file) throws IOException {
        PackManifest.require(Files.isRegularFile(file), "Missing image: " + file);
        BufferedImage image = ImageIO.read(file.toFile());
        PackManifest.require(image != null, "Not an image: " + file);
        return image;
    }
}
