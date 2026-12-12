package dev.voldechse.replayframework.studio.gui.layout;

import java.util.Map;
import net.kyori.adventure.key.Key;

/**
 * A TrueType font of the pack. The client draws its glyphs with fractional widths, which the pack
 * generator measured, so that the code knows where a text ends.
 *
 * @param font the font to set on a text
 * @param advances the width of each glyph, in units, by code point
 */
public record Typeface(Key font, Map<Integer, Double> advances) {

    public Typeface {
        advances = Map.copyOf(advances);
    }

    /** Width of a glyph, or null if the font has none for it. */
    Double advance(int character) {
        return advances.get(character);
    }
}
