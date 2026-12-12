package dev.voldechse.replayframework.studio.gui.layout;

import java.util.Locale;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;

/**
 * Puts the images of the pack together on one line of text, for what is not a dialog, such as the
 * playback overlay. Every image is placed at an x position from the start of the line and leaves
 * the cursor where it was, so that images can lie on each other and under a text.
 */
public final class Strip {

    private final Layouts layouts;

    public Strip(Layouts layouts) {
        this.layouts = layouts;
    }

    /** Moves the cursor; a negative width moves it back. */
    public Component space(int width) {
        return Glyphs.of(layouts.font(), Glyphs.space(width));
    }

    /** An image of the pack that moves the cursor past it, for a text that is centred as a whole. */
    public Component inline(String name) {
        return Glyphs.of(layouts.font(), layouts.image(name).rows().getFirst());
    }

    /** An image of the pack at x, with the cursor left where it was. */
    public Component image(String name, int x) {
        Layouts.Image image = layouts.image(name);
        // The image advances one unit more than it is wide.
        return space(x).append(Glyphs.of(layouts.font(), image.rows().getFirst()))
                .append(space(-(x + image.width() + 1)));
    }

    /** A white image of the pack at x in a colour, with the cursor left where it was. */
    public Component tinted(String name, int x, net.kyori.adventure.text.format.TextColor color) {
        Layouts.Image image = layouts.image(name);
        return space(x).append(Glyphs.of(layouts.font(), image.rows().getFirst(), color))
                .append(space(-(x + image.width() + 1)));
    }

    /** A bar of the given width at x: the pack's two ends with fills of 2^k units between them. */
    public Component bar(String name, int x, int width) {
        Layouts.Image left = layouts.image(name + "l");
        Layouts.Image right = layouts.image(name + "r");
        TextComponent.Builder out = Component.text().append(space(x))
                .append(Glyphs.of(layouts.font(), left.rows().getFirst())).append(space(-1));
        out.append(fills(name + "m", width - left.width() - right.width()));
        out.append(Glyphs.of(layouts.font(), right.rows().getFirst())).append(space(-1));
        return out.append(space(-(x + width))).build();
    }

    /** A bar without ends, such as a track, of the given width at x: fills of 2^k units. */
    public Component fill(String name, int x, int width) {
        if (width <= 0) {
            return Component.empty();
        }
        return Component.text().append(space(x)).append(fills(name + "m", width))
                .append(space(-(x + width))).build();
    }

    private Component fills(String prefix, int width) {
        TextComponent.Builder out = Component.text();
        for (int bit = Layouts.BAR_BITS - 1; bit >= 0; bit--) {
            if ((width >> bit & 1) != 0) {
                // An image advances one unit more than it is wide.
                out.append(Glyphs.of(layouts.font(), layouts.image(prefix + bit).rows().getFirst())).append(space(-1));
            }
        }
        return out.build();
    }

    /** The width in units a text takes for a player with that locale. */
    public int width(Component text, Locale locale) {
        return TextMetrics.fit(text, locale, Integer.MAX_VALUE, layouts.typefaces()).width();
    }

    /** The text the way it is measured, with its translations resolved. */
    public Component render(Component text, Locale locale) {
        return TextMetrics.fit(text, locale, Integer.MAX_VALUE, layouts.typefaces()).text();
    }
}
