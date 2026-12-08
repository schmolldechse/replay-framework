package dev.voldechse.replayframework.studio.dialog.layout;

import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Function;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.TextColor;

/**
 * Turns a canvas into one message: the first line draws the panel, which hangs behind the lines
 * that follow. Every line is exactly one unit wider than the panel, as the client centers lines.
 */
final class Renderer {

    private static final Key DEFAULT_FONT = Key.key("minecraft", "default");
    private static final TextColor INK = TextColor.color(0xF0EFEC);
    private static final TextColor MUTED = TextColor.color(0x98968F);
    private static final int INSET = 6;

    private final LayoutSpec spec;

    Renderer(LayoutSpec spec) {
        this.spec = spec;
    }

    /** @param click makes the click event that runs an action */
    Component render(Canvas canvas, Locale locale, Function<Consumer<ScreenClick>, ClickEvent<?>> click) {
        TextComponent.Builder out = Component.text();
        out.append(Glyphs.of(spec.font(), spec.panel()));
        for (int line = 1; line < spec.panelHeight() / 9; line++) {
            int row = line % 2 == 1 && line / 2 < spec.rows() ? line / 2 : -1;
            out.appendNewline()
                    .append(space(spec.padding()))
                    .append(cell(canvas.menu(), row, spec.menuRowWidth(), Glyphs.MENU_BAR, locale, click))
                    .append(space(2 * spec.padding() + spec.gap()))
                    .append(cell(canvas.content(), row, spec.contentRowWidth(), Glyphs.CONTENT_BAR, locale, click))
                    .append(space(spec.padding() + 1));
        }
        // The close button: a gap, the button, and room for the part of it below its line.
        out.appendNewline().appendNewline()
                .append(close(canvas.close(), locale, click))
                .appendNewline();
        return out.build();
    }

    private Component close(Component label, Locale locale,
            Function<Consumer<ScreenClick>, ClickEvent<?>> click) {
        int width = spec.closeWidth();
        TextMetrics.Fitted text = TextMetrics.fit(label, locale, width - 2 * INSET);
        int before = (width - text.width()) / 2;
        int left = (spec.panelWidth() - width) / 2;
        Component button = Component.text()
                .append(Glyphs.of(spec.font(), Glyphs.CLOSE + Glyphs.space(-(width + 1))))
                .append(Glyphs.of(spec.font(), Glyphs.fill(before)))
                .append(Component.text().font(DEFAULT_FONT).color(INK).append(text.text()))
                .append(Glyphs.of(spec.font(), Glyphs.fill(width - before - text.width())))
                .clickEvent(click.apply(ScreenClick::close))
                .build();
        return Component.text()
                .append(space(left))
                .append(button)
                .append(space(spec.panelWidth() + 1 - left - width))
                .build();
    }

    private Component space(int width) {
        return Glyphs.of(spec.font(), Glyphs.space(width));
    }

    private Component cell(Canvas.Column column, int row, int width, char bar, Locale locale,
            Function<Consumer<ScreenClick>, ClickEvent<?>> click) {
        Canvas.Cell cell = row < 0 ? null : column.row(row);
        if (cell == null) {
            return space(width);
        }
        int before = INSET + cell.indent();
        TextMetrics.Fitted text = TextMetrics.fit(cell.text(), locale, width - before);
        TextComponent.Builder out = Component.text();
        if (cell.selected()) {
            out.append(Glyphs.of(spec.font(), bar + Glyphs.space(-(width + 1))));
        }
        TextColor color = cell.selected() || cell.action() == null ? INK : MUTED;
        out.append(Glyphs.of(spec.font(), Glyphs.fill(before)))
                .append(Component.text().font(DEFAULT_FONT).color(color).append(text.text()))
                .append(Glyphs.of(spec.font(), Glyphs.fill(width - before - text.width())));
        if (cell.action() != null) {
            out.clickEvent(click.apply(cell.action()));
            if (cell.tooltip() != null) {
                out.hoverEvent(HoverEvent.showText(cell.tooltip()));
            }
        }
        return out.build();
    }
}
