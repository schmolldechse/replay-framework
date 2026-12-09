package dev.voldechse.replayframework.studio.pack;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * The manifest the plugin reads ({@code gui-layout.properties}, see {@code studio.gui.layout.Layouts}):
 * the glyphs of every image, the layouts and the widths of the typefaces.
 */
final class LayoutManifest {

    private final StringBuilder out = new StringBuilder();

    LayoutManifest(String font) {
        line("font", font);
    }

    /** An image: its size, the height of its tile rows and the glyphs of each row. */
    void image(String name, int width, int height, int tileHeight, List<String> rows) {
        line("image." + name, width + ":" + height + ":" + tileHeight + ":" + String.join("|", rows));
    }

    void layout(PackManifest.Layout layout) {
        String prefix = "layout." + layout.name() + ".";
        line(prefix + "panel", layout.panel());
        line(prefix + "regions", layout.regions().stream()
                .map(r -> r.name() + ":" + r.x() + ":" + r.width() + ":" + r.line() + ":" + r.lines())
                .collect(Collectors.joining(",")));
        line(prefix + "buttonWidth", String.valueOf(layout.buttonWidth()));
        line(prefix + "columns", String.valueOf(layout.columns()));
    }

    void typeface(String name, String font, Map<Integer, Double> advances) {
        line("typeface." + name, font + ":" + advances.entrySet().stream()
                .map(e -> Integer.toHexString(e.getKey()) + "=" + String.format(Locale.ROOT, "%.3f", e.getValue()))
                .collect(Collectors.joining(",")));
    }

    void write(Path file) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, out, StandardCharsets.US_ASCII);
    }

    private void line(String key, String value) {
        out.append(key).append('=').append(value).append('\n');
    }
}
