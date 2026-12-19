package dev.voldechse.replayframework.studio.gui.layout;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;

/** The characters of the generated font. The pack generator uses the same code points. */
final class Glyphs {

    static final int FILL = 0xE010;
    static final int FORWARD = 0xE100;
    static final int BACK = 0xE120;

    private static final TextColor WHITE = TextColor.color(0xFFFFFF);

    private Glyphs() {
    }

    /** Moves the cursor; a negative width moves it back. Not clickable. */
    static String space(int width) {
        StringBuilder out = new StringBuilder();
        int base = width < 0 ? BACK : FORWARD;
        for (int rest = Math.abs(width), bit = 0; rest > 0; rest >>= 1, bit++) {
            if ((rest & 1) != 0) {
                out.append((char) (base + bit));
            }
        }
        return out.toString();
    }

    /**
     * Width made of invisible bitmap glyphs, which the client counts as clickable, unlike spaces.
     * Each advances one more than its width, hence the step back.
     */
    static String fill(int width) {
        StringBuilder out = new StringBuilder();
        int rest = width;
        for (int bit = 7; bit >= 0; bit--) {
            while (rest >= 1 << bit) {
                out.append((char) (FILL + bit)).append(space(-1));
                rest -= 1 << bit;
            }
        }
        return out.toString();
    }

    static Component of(Key font, String glyphs) {
        return of(font, glyphs, WHITE);
    }

    /** Glyphs of a white image, which the client multiplies with the colour. */
    static Component of(Key font, String glyphs, TextColor color) {
        return Component.text(glyphs).font(font).color(color).shadowColor(ShadowColor.none());
    }
}
