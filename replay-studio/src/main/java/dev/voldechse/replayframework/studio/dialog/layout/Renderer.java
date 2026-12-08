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
    private static final int INSET = 6;

    private final LayoutSpec spec;
    private final Theme theme;

    Renderer(LayoutSpec spec, Theme theme) {
        this.spec = spec;
        this.theme = theme;
    }

    /** @param click makes the click event that runs an action */
    Component render(Canvas canvas, Locale locale, Function<Consumer<ScreenClick>, ClickEvent<?>> click) {
        TextComponent.Builder out = Component.text();
        out.append(Glyphs.of(spec.font(), spec.panel()));
        for (int line = 1; line < spec.panelHeight() / 9; line++) {
            int row = line % 2 == 1 && line / 2 < spec.rows() ? line / 2 : -1;
            out.appendNewline();
            int cursor = 0;
            for (LayoutSpec.Region region : spec.regions()) {
                out.append(space(region.x() - cursor))
                        .append(row(row < 0 ? null : canvas.region(region.name()).row(row), region, locale, click));
                cursor = region.x() + region.width();
            }
            out.append(space(spec.panelWidth() + 1 - cursor));
        }
        return out.build();
    }

    /**
     * The label of the client's button below the panel: our image with the text on it. It is as
     * wide as the image, so the client centers both on the button.
     */
    Component closeLabel(Component label, Locale locale) {
        int width = spec.closeWidth();
        TextMetrics.Fitted text = TextMetrics.fit(label, locale, width - 2 * INSET);
        int before = (width - text.width()) / 2;
        // Two images advance one unit more than they are wide, even with the seam closed.
        return Component.text()
                .append(Glyphs.of(spec.font(), spec.close() + Glyphs.space(-(width + 1))))
                .append(space(before))
                .append(Component.text().font(DEFAULT_FONT).color(theme.text()).append(text.text()))
                .append(space(width - before - text.width()))
                .build();
    }

    private Component space(int width) {
        return Glyphs.of(spec.font(), Glyphs.space(width));
    }

    private Component row(Row row, LayoutSpec.Region region, Locale locale,
            Function<Consumer<ScreenClick>, ClickEvent<?>> click) {
        if (row == null) {
            return space(region.width());
        }
        TextComponent.Builder out = Component.text();
        if (row.selected()) {
            out.append(Glyphs.of(spec.font(), region.marker() + Glyphs.space(-(region.width() + 1))));
        }
        int before = INSET + row.indent();
        out.append(Glyphs.of(spec.font(), Glyphs.fill(before)));
        // The segment without a width, or else the last one, takes what the others leave.
        int flexible = row.segments().size() - 1;
        int fixed = 0;
        for (int i = 0; i < row.segments().size(); i++) {
            if (row.segments().get(i).width() == 0) {
                flexible = i;
            }
        }
        for (int i = 0; i < row.segments().size(); i++) {
            fixed += i == flexible ? 0 : row.segments().get(i).width();
        }
        for (int i = 0; i < row.segments().size(); i++) {
            Row.Segment segment = row.segments().get(i);
            int width = i == flexible ? region.width() - before - fixed : segment.width();
            out.append(segment(segment, width, row.selected(), locale, click));
        }
        return out.build();
    }

    private Component segment(Row.Segment segment, int width, boolean selected, Locale locale,
            Function<Consumer<ScreenClick>, ClickEvent<?>> click) {
        TextMetrics.Fitted text = TextMetrics.fit(segment.text(), locale, width);
        TextColor color = selected || segment.action() == null ? theme.text() : theme.clickable();
        TextComponent.Builder out = Component.text()
                .append(Component.text().font(DEFAULT_FONT).color(color).append(text.text()))
                .append(Glyphs.of(spec.font(), Glyphs.fill(width - text.width())));
        if (segment.action() != null) {
            out.clickEvent(click.apply(segment.action()));
            if (segment.tooltip() != null) {
                out.hoverEvent(HoverEvent.showText(segment.tooltip()));
            }
        }
        return out.build();
    }
}
