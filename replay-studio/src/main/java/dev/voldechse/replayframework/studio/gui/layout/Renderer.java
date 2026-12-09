package dev.voldechse.replayframework.studio.gui.layout;

import dev.voldechse.replayframework.studio.gui.ButtonStyle;
import dev.voldechse.replayframework.studio.gui.Canvas;
import dev.voldechse.replayframework.studio.gui.Navigation;
import dev.voldechse.replayframework.studio.gui.Row;
import dev.voldechse.replayframework.studio.gui.Theme;
import java.util.Comparator;
import java.util.List;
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
public final class Renderer {

    private static final Key DEFAULT_FONT = Key.key("minecraft", "default");
    private static final int INSET = 6;

    private final Layouts layouts;
    private final Layouts.Layout layout;
    private final Theme theme;

    public Renderer(Layouts layouts, Layouts.Layout layout, Theme theme) {
        this.layouts = layouts;
        this.layout = layout;
        this.theme = theme;
    }

    /** Width of every line. */
    public int lineWidth() {
        return layout.panel().width() + 1;
    }

    /** @param click makes the click event that runs an action */
    public Component render(Canvas canvas, Locale locale, Function<Consumer<Navigation>, ClickEvent<?>> click) {
        TextComponent.Builder out = Component.text();
        List<Layouts.Region> regions = layout.regions().stream()
                .sorted(Comparator.comparingInt(Layouts.Region::x)).toList();
        int width = lineWidth();
        for (int line = 0; line < layout.lines(); line++) {
            if (line > 0) {
                out.appendNewline();
            }
            int cursor = 0;
            if (line == 0) {
                // Every row of tiles hangs from the first line, so that nothing of the panel is
                // drawn over what the lines below put on it.
                for (String tiles : layout.panel().rows()) {
                    out.append(glyphs(tiles + Glyphs.space(-width)));
                }
            }
            for (Layouts.Region region : regions) {
                int own = line - region.line();
                if (own < 0 || own >= region.lines()) {
                    continue;
                }
                out.append(space(region.x() - cursor))
                        .append(row(canvas.region(region.name()).row(own), region, locale, click));
                cursor = region.x() + region.width();
            }
            out.append(space(width - cursor));
        }
        return out.build();
    }

    /**
     * The label of a client's button below the panel: our image with the text on it, and an icon in
     * front of the text when there is one. It is as
     * wide as the image, so the client centers both on the button.
     */
    public Component buttonLabel(ButtonStyle style, String icon, Component label, Locale locale) {
        int width = layout.buttonWidth();
        Layouts.Image image = layouts.image(style.image(width));
        Layouts.Image mark = icon == null ? null : layouts.image("bi_" + icon);
        int markWidth = mark == null ? 0 : mark.width() + BUTTON_ICON_GAP;
        TextMetrics.Fitted text = TextMetrics.fit(label, locale, width - 2 * INSET - markWidth, layouts.typefaces());
        int before = (width - text.width() - markWidth) / 2;
        // An image advances one unit more than it is wide.
        TextComponent.Builder out = Component.text()
                .append(glyphs(image.rows().getFirst() + Glyphs.space(-(width + 1))))
                .append(space(before));
        if (mark != null) {
            out.append(glyphs(mark.rows().getFirst())).append(space(BUTTON_ICON_GAP - 1));
        }
        return out.append(Component.text().font(DEFAULT_FONT).color(theme.text()).append(text.text()))
                .append(space(width - before - markWidth - text.width()))
                .build();
    }

    /** Room between the icon of a button and its text. */
    private static final int BUTTON_ICON_GAP = 4;

    private Component glyphs(String glyphs) {
        return Glyphs.of(layouts.font(), glyphs);
    }

    private Component space(int width) {
        return glyphs(Glyphs.space(width));
    }

    private Component row(Row row, Layouts.Region region, Locale locale,
            Function<Consumer<Navigation>, ClickEvent<?>> click) {
        if (row == null) {
            return space(region.width());
        }
        TextComponent.Builder out = Component.text();
        for (Row.Sprite sprite : row.sprites()) {
            if (sprite.under() != null) {
                int[] under = widths(sprite.under(), region, locale);
                int x = INSET + sprite.under().indent();
                for (int i = 0; i < sprite.segment(); i++) {
                    x += under[i];
                }
                int width = 0;
                for (int i = sprite.segment(); i <= sprite.last(); i++) {
                    width += under[i];
                }
                if (sprite.mark()) {
                    Layouts.Image image = layouts.image(sprite.name());
                    int at = x + width;
                    out.append(space(at)).append(glyphs(image.rows().getFirst()))
                            .append(space(-(at + image.width() + 1)));
                    continue;
                }
                width -= 2 * sprite.inset();
                x += sprite.inset();
                out.append(space(x)).append(bar(sprite.name(), width)).append(space(-(x + width)));
                continue;
            }
            Layouts.Image image = layouts.image(sprite.name());
            // The image advances one unit more than it is wide.
            out.append(space(sprite.x()))
                    .append(glyphs(image.rows().getFirst()))
                    .append(space(-(sprite.x() + image.width() + 1)));
        }
        int before = INSET + row.indent();
        // The room in front of the first segment belongs to it when it can be clicked, so that a
        // whole card or bar answers a click and not just its text.
        TextComponent.Builder gutter = Component.text().append(glyphs(Glyphs.fill(before)));
        Row.Segment first = row.segments().isEmpty() ? null : row.segments().getFirst();
        if (first != null && first.action() != null) {
            gutter.clickEvent(click.apply(first.action()));
            if (first.tooltip() != null) {
                gutter.hoverEvent(HoverEvent.showText(first.tooltip()));
            }
        }
        out.append(gutter);
        int[] widths = widths(row, region, locale);
        for (int i = 0; i < widths.length; i++) {
            out.append(segment(row.segments().get(i), widths[i], locale, click));
        }
        return out.build();
    }

    /**
     * The widths of the segments of a row. A natural segment is as wide as its text; the segment
     * without a width, or else the last one, takes what the others leave.
     */
    private int[] widths(Row row, Layouts.Region region, Locale locale) {
        int before = INSET + row.indent();
        int[] widths = new int[row.segments().size()];
        int flexible = widths.length - 1;
        for (int i = 0; i < widths.length; i++) {
            Row.Segment segment = row.segments().get(i);
            widths[i] = segment.width() == Row.NATURAL
                    ? TextMetrics.fit(segment.text(), locale, region.width(), layouts.typefaces()).width()
                            + 2 * segment.pad()
                    : segment.width();
            if (segment.width() == 0) {
                flexible = i;
            }
        }
        int fixed = 0;
        for (int i = 0; i < widths.length; i++) {
            fixed += i == flexible ? 0 : widths[i];
        }
        widths[flexible] = region.width() - before - fixed;
        return widths;
    }

    /** A bar of the given width: the pack's two ends with fills of 2^k units between them. */
    private Component bar(String name, int width) {
        Layouts.Image left = layouts.image(name + "l");
        Layouts.Image right = layouts.image(name + "r");
        // An image advances one unit more than it is wide.
        TextComponent.Builder out = Component.text()
                .append(glyphs(left.rows().getFirst())).append(space(-1));
        int length = width - left.width() - right.width();
        for (int bit = Layouts.BAR_BITS - 1; bit >= 0; bit--) {
            if ((length >> bit & 1) != 0) {
                out.append(glyphs(layouts.image(name + "m" + bit).rows().getFirst())).append(space(-1));
            }
        }
        return out.append(glyphs(right.rows().getFirst())).append(space(-1)).build();
    }

    /** Room left empty on both sides of a rule. */
    private static final int RULE_GAP = 4;

    /** A line of the given width, put together from the rules of 2^k units that the pack holds. */
    private Component rule(int width) {
        TextComponent.Builder out = Component.text().append(space(RULE_GAP));
        int length = width - 2 * RULE_GAP;
        for (int bit = Layouts.RULE_BITS - 1; bit >= 0; bit--) {
            if ((length >> bit & 1) != 0) {
                // An image advances one unit more than it is wide.
                out.append(glyphs(layouts.image("rule" + bit).rows().getFirst())).append(space(-1));
            }
        }
        return out.append(space(RULE_GAP)).build();
    }

    private Component segment(Row.Segment segment, int width, Locale locale,
            Function<Consumer<Navigation>, ClickEvent<?>> click) {
        if (segment.line()) {
            return rule(width);
        }
        TextMetrics.Fitted text = TextMetrics.fit(segment.text(), locale, width - 2 * segment.pad(),
                layouts.typefaces());
        TextColor color = segment.action() == null && segment.copy() == null ? theme.text() : theme.clickable();
        int before = switch (segment.align()) {
            case START -> segment.pad();
            case CENTER -> (width - text.width()) / 2;
            case END -> width - text.width() - segment.pad();
        };
        TextComponent.Builder out = Component.text()
                .append(glyphs(Glyphs.fill(before)))
                .append(Component.text().font(DEFAULT_FONT).color(color).append(text.text()))
                .append(glyphs(Glyphs.fill(width - before - text.width())));
        if (segment.action() != null || segment.copy() != null) {
            out.clickEvent(segment.copy() != null ? ClickEvent.copyToClipboard(segment.copy())
                    : click.apply(segment.action()));
            if (segment.tooltip() != null) {
                out.hoverEvent(HoverEvent.showText(segment.tooltip()));
            }
        }
        return out.build();
    }
}
