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

    private static final LayoutSpec SPEC = new LayoutSpec(Key.key("test", "ui"), 304, 180,
            "\uE000\uE120\uE001", 300, "\uE004\uE120\uE005", List.of(
                    new LayoutSpec.Region("menu", 5, 90, '\uE040'),
                    new LayoutSpec.Region("content", 109, 190, '\uE041')));

    @Test
    void everyRowLineIsOneUnitWiderThanThePanel() {
        Canvas canvas = new Canvas(SPEC);
        canvas.region("menu").header(Component.text("Menu"))
                .add(Entry.of(Component.text("All"), click -> { }).selected(true),
                        Entry.of(Component.text("Nested entry"), click -> { }).indented());
        canvas.region("content").header(Component.text("A title far too long for its region ".repeat(3)))
                .add(new Text(Component.text("Plain")),
                        new Toggle(Component.text("Mine"), true, click -> { }),
                        new Stepper(Component.text("Days"), 7, 1, 30, days -> click -> { }))
                .footer(new Pager(0, 3, page -> click -> { }));
        List<Object> clicks = new ArrayList<>();

        Component body = new Renderer(SPEC, Theme.standard()).render(canvas, Locale.US, action -> {
            clicks.add(action);
            return ClickEvent.custom(Key.key("test", "click"));
        });

        StringBuilder text = new StringBuilder();
        flatten(body, text);
        String[] lines = text.toString().split("\n");
        assertEquals(20, lines.length);
        for (int line = 1; line < lines.length; line++) {
            assertEquals(305, width(lines[line]), "line " + line);
        }
        // two entries, the toggle's two parts, two of the stepper and two of the pager
        assertEquals(8, clicks.size());
    }

    @Test
    void theCloseLabelIsAsWideAsItsImage() {
        StringBuilder text = new StringBuilder();

        flatten(new Renderer(SPEC, Theme.standard()).closeLabel(Component.text("Close"), Locale.US), text);

        assertEquals(300, width(text.toString()));
    }

    @Test
    void aColumnRefusesMoreRowsThanFit() {
        Canvas.Area area = new Canvas(SPEC).region("content");
        area.footer(Text.empty());
        while (area.remaining() > 0) {
            area.add(Text.empty());
        }

        assertThrows(IllegalStateException.class, () -> area.add(Text.empty()));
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
            } else if (c == '\uE004' || c == '\uE005') {
                width += SPEC.closeWidth() / 2 + 1;
            } else if (c == '\uE040') {
                width += 91;
            } else if (c == '\uE041') {
                width += 191;
            } else {
                width += TextMetrics.advance(c, false);
            }
        }
        return width;
    }
}
