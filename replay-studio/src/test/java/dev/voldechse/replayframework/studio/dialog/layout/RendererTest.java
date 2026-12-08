package dev.voldechse.replayframework.studio.dialog.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.ClickEvent;
import org.junit.jupiter.api.Test;

class RendererTest {

    private static final LayoutSpec SPEC =
            new LayoutSpec(Key.key("test", "ui"), 304, 180, 100, 4, 5, 120, "");

    @Test
    void everyRowLineIsOneUnitWiderThanThePanel() {
        Canvas canvas = new Canvas(SPEC);
        canvas.menu().header(Component.text("Menu"))
                .button(Component.text("All"), true, null, click -> { })
                .child(Component.text("Nested entry"), false, click -> { });
        canvas.content().header(Component.text("A title far too long for its column ".repeat(3)))
                .text(Component.text("Plain"))
                .footer(Component.text("Back"), click -> { });
        List<Object> clicks = new ArrayList<>();

        Component body = new Renderer(SPEC).render(canvas, Locale.US, action -> {
            clicks.add(action);
            return ClickEvent.custom(Key.key("test", "click"));
        });

        StringBuilder text = new StringBuilder();
        flatten(body, text);
        String[] lines = text.toString().split("\n");
        assertEquals(22, lines.length);
        assertEquals(305, width(lines[21]), "close button");
        for (int line = 1; line < 20; line++) {
            assertEquals(305, width(lines[line]), "line " + line);
        }
        assertEquals(4, clicks.size());
    }

    @Test
    void aColumnRefusesMoreRowsThanFit() {
        Canvas.Column column = new Canvas(SPEC).content();
        column.footer(Component.text("Back"), click -> { });
        while (column.remaining() > 0) {
            column.space();
        }

        assertThrows(IllegalStateException.class, column::space);
    }

    @Test
    void longTextIsCutToTheLimit() {
        TextMetrics.Fitted fitted = TextMetrics.fit(Component.text("wwwwwwwwwwwwwwwwwwww"), Locale.US, 60);

        assertTrue(fitted.width() <= 60);
        assertTrue(((TextComponent) fitted.text()).content().endsWith("..."));
    }

    private static void flatten(Component component, StringBuilder into) {
        if (component instanceof TextComponent literal) {
            into.append(literal.content());
        }
        component.children().forEach(child -> flatten(child, into));
    }

    /** Advances as the client sees them: spacing and filler glyphs, bars and letters. */
    private static int width(String line) {
        int width = 0;
        for (char c : line.toCharArray()) {
            if (c >= Glyphs.BACK) {
                width -= 1 << (c - Glyphs.BACK);
            } else if (c >= Glyphs.FORWARD) {
                width += 1 << (c - Glyphs.FORWARD);
            } else if (c >= Glyphs.FILL && c < Glyphs.FILL + 8) {
                width += (1 << (c - Glyphs.FILL)) + 1;
            } else if (c == Glyphs.CLOSE) {
                width += SPEC.closeWidth() + 1;
            } else if (c == Glyphs.MENU_BAR) {
                width += SPEC.menuRowWidth() + 1;
            } else if (c == Glyphs.CONTENT_BAR) {
                width += SPEC.contentRowWidth() + 1;
            } else {
                width += TextMetrics.advance(c, false);
            }
        }
        return width;
    }
}
