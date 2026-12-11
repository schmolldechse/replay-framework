package dev.voldechse.replayframework.studio.pack;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.google.gson.annotations.SerializedName;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * What {@code art/render.ts} declares: the images with their size in units, the dialog layouts and
 * the fonts. Read from {@code generated/pack.json}; file paths in it are relative to that file.
 *
 * @param namespace the namespace of the pack's assets
 * @param scale pixels per unit in the images
 * @param images every image, in the order its glyphs get code points
 * @param layouts the dialog backgrounds and the areas that hold text
 * @param typefaces TrueType fonts for text
 */
public record PackManifest(String namespace, int scale, List<Image> images, List<Layout> layouts,
        List<Typeface> typefaces) {

    /** How an image is drawn: a panel behind a dialog, a sprite on a line, a button's label, a piece of the playback overlay, or a frame of the spinner in the middle of the screen. */
    public enum Kind {
        @SerializedName("panel") PANEL,
        @SerializedName("sprite") SPRITE,
        @SerializedName("button") BUTTON,
        @SerializedName("overlay") OVERLAY,
        @SerializedName("spinner") SPINNER
    }

    /**
     * @param scale pixels per unit of this image when it differs from the manifest's, else null
     */
    public record Image(String name, Kind kind, int width, int height, Integer scale) {

        /** Pixels per unit of this image. */
        public int scale(int fallback) {
            return scale == null ? fallback : scale;
        }
    }

    public record Region(String name, int x, int width, int line, int lines) {
    }

    public record Layout(String name, String panel, List<Region> regions, int buttonWidth, int columns) {
    }

    /**
     * @param size the em in units
     * @param oversample rasterisation per unit
     * @param shift x and y in units; positive y moves down
     */
    public record Typeface(String name, String file, String license, double size, double oversample, int[] shift) {
    }

    public PackManifest {
        images = List.copyOf(Objects.requireNonNullElse(images, List.of()));
        layouts = List.copyOf(Objects.requireNonNullElse(layouts, List.of()));
        typefaces = List.copyOf(Objects.requireNonNullElse(typefaces, List.of()));
    }

    public static PackManifest read(Path file) throws IOException {
        PackManifest manifest;
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            manifest = new Gson().fromJson(reader, PackManifest.class);
        } catch (JsonParseException failure) {
            throw new IllegalArgumentException("Unreadable " + file + ": " + failure.getMessage(), failure);
        }
        manifest.validate();
        return manifest;
    }

    public Image image(String name) {
        return images.stream().filter(image -> image.name().equals(name)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("No image " + name));
    }

    private void validate() {
        require(namespace != null && namespace.matches("[a-z0-9_.-]+"), "the namespace is missing or invalid");
        require(scale >= 1 && scale <= Glyphs.ATLAS_PIXELS, "scale must be between 1 and " + Glyphs.ATLAS_PIXELS);
        Set<String> names = new HashSet<>();
        for (Image image : images) {
            require(names.add(image.name()), "image " + image.name() + " is declared twice");
            require(image.kind() != Kind.BUTTON || image.height() == Glyphs.BUTTON_HEIGHT,
                    image.name() + " must be " + Glyphs.BUTTON_HEIGHT + " high");
            require(image.kind() != Kind.OVERLAY || image.height() == Glyphs.OVERLAY_HEIGHT,
                    image.name() + " must be " + Glyphs.OVERLAY_HEIGHT + " high");
            require(image.kind() != Kind.SPINNER || image.height() == Glyphs.SPINNER_HEIGHT,
                    image.name() + " must be " + Glyphs.SPINNER_HEIGHT + " high");
        }
        for (Layout layout : layouts) {
            Image panel = image(layout.panel());
            require(panel.kind() == Kind.PANEL, layout.panel() + " is not a panel");
            require(panel.height() % Glyphs.LINE == 0, layout.panel() + " must be whole lines high");
            for (Region region : layout.regions()) {
                require(region.x() + region.width() <= panel.width()
                        && region.line() + region.lines() <= panel.height() / Glyphs.LINE,
                        "region " + region.name() + " lies outside " + layout.panel());
            }
        }
        for (Typeface typeface : typefaces) {
            require(typeface.shift() != null && typeface.shift().length == 2, typeface.name() + " needs shift [x, y]");
        }
    }

    static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalArgumentException(message);
        }
    }
}
