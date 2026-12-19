package dev.voldechse.replayframework.studio.gui.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Locale;
import java.util.Map;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import org.junit.jupiter.api.Test;

class TextMetricsTest {

    private static final Key BRAND = Key.key("replay_studio", "brand");
    private static final Map<Key, Typeface> TYPEFACES = Map.of(BRAND,
            new Typeface(BRAND, Map.of((int) 'M', 9.6, (int) 'a', 5.4, (int) '.', 3.0, (int) '?', 6.0)));

    @Test
    void measuresTheDefaultFontInWholeUnits() {
        assertEquals(12, TextMetrics.fit(Component.text("ab"), Locale.ROOT, 100, TYPEFACES).width());
    }

    @Test
    void measuresATypefaceWithItsFractionalWidthsAndRoundsOnce() {
        // 9.6 + 5.4 + 5.4 = 20.4
        assertEquals(20, TextMetrics.fit(Component.text("Maa").font(BRAND), Locale.ROOT, 100, TYPEFACES).width());
    }

    @Test
    void childrenInheritTheFont() {
        Component text = Component.text("M").font(BRAND).append(Component.text("a"));
        assertEquals(15, TextMetrics.fit(text, Locale.ROOT, 100, TYPEFACES).width());
    }

    @Test
    void replacesGlyphsTheTypefaceLacks() {
        assertEquals(16, TextMetrics.fit(Component.text("Mx").font(BRAND), Locale.ROOT, 100, TYPEFACES).width());
    }

    @Test
    void cutsATypefaceTextWithItsOwnWidths() {
        TextMetrics.Fitted fitted = TextMetrics.fit(Component.text("Maaaa").font(BRAND), Locale.ROOT, 22, TYPEFACES);
        // "..." takes 9; M takes 9.6, which is the last that fits in 22
        assertEquals(19, fitted.width());
    }
}
