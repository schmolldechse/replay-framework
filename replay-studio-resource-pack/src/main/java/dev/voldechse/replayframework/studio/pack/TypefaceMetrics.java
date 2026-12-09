package dev.voldechse.replayframework.studio.pack;

import java.awt.Font;
import java.awt.FontFormatException;
import java.awt.font.FontRenderContext;
import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Measures the glyphs of a font the way the client lays them out: an em of {@code size} units,
 * fractional advances, no kerning. The plugin needs these widths to know where a text ends.
 */
final class TypefaceMetrics {

    private TypefaceMetrics() {
    }

    /** Advances of printable ASCII and Latin-1, by code point. */
    static Map<Integer, Double> advances(Path file, double size) throws IOException {
        System.setProperty("java.awt.headless", "true");
        Font font;
        try {
            font = Font.createFont(Font.TRUETYPE_FONT, file.toFile()).deriveFont((float) size);
        } catch (FontFormatException failure) {
            throw new IllegalArgumentException("Not a TrueType font: " + file, failure);
        }
        FontRenderContext context = new FontRenderContext(null, true, true);
        Map<Integer, Double> advances = new LinkedHashMap<>();
        for (int character = 0x20; character <= 0xFF; character++) {
            if (character > 0x7E && character < 0xA0 || !font.canDisplay(character)) {
                continue;
            }
            advances.put(character, (double) font.createGlyphVector(context, Character.toString(character))
                    .getGlyphMetrics(0).getAdvanceX());
        }
        return advances;
    }
}
