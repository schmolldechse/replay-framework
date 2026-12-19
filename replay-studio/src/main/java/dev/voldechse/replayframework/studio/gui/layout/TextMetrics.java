package dev.voldechse.replayframework.studio.gui.layout;

import java.util.Locale;
import java.util.Map;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.TranslatableComponent;
import net.kyori.adventure.text.format.Style;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.translation.GlobalTranslator;

/**
 * Widths in the client's default font. Translations are resolved for the reader first, as their
 * width differs between languages. Characters whose width is not known are shown as {@code ?}, as a
 * wrong width would shift the whole line.
 */
public final class TextMetrics {

    /** Characters beyond ASCII with a known width: the middle dot and western letters. */
    private static final String BEYOND_ASCII = "\u00B7\u00C4\u00D6\u00DC\u00E4\u00F6\u00FC\u00DF"
            + "\u00E0\u00E7\u00E8\u00E9\u00F1";

    private TextMetrics() {
    }

    static int advance(int character, boolean bold) {
        int width = switch (character) {
            case 'i', '!', '.', ',', ':', ';', '|', '\'', '\u00B7' -> 2;
            case 'l', '`' -> 3;
            case ' ', 'I', 't', '[', ']' -> 4;
            case 'f', 'k', '<', '>', '(', ')', '"', '*', '{', '}' -> 5;
            case '@', '~' -> 7;
            default -> 6;
        };
        return bold ? width + 1 : width;
    }

    /** A text on one line, cut to fit, with the width it takes. */
    record Fitted(Component text, int width) {
    }

    private static final Key DEFAULT_FONT = Key.key("minecraft", "default");

    /** The width of a character in a font: the pack's fractional widths, else the default font's. */
    private static double advance(int character, boolean bold, Typeface typeface) {
        if (typeface == null) {
            return advance(character, bold);
        }
        Double advance = typeface.advance(character);
        return advance == null ? typeface.advance('?') : advance;
    }

    static Fitted fit(Component text, Locale locale, int limit, Map<Key, Typeface> typefaces) {
        Component rendered = known(GlobalTranslator.render(text, locale), null, typefaces);
        int width = (int) Math.round(width(rendered, false, null, typefaces));
        if (width <= limit) {
            return new Fitted(rendered, width);
        }
        // Cutting keeps the outer style only.
        Style style = rendered.style();
        boolean bold = style.decoration(TextDecoration.BOLD) == TextDecoration.State.TRUE;
        Typeface typeface = style.font() == null ? null : typefaces.get(style.font());
        StringBuilder plain = new StringBuilder();
        collect(rendered, plain);
        double used = 3 * advance('.', bold, typeface);
        StringBuilder kept = new StringBuilder();
        for (int character : plain.codePoints().toArray()) {
            if (used + advance(character, bold, typeface) > limit) {
                break;
            }
            used += advance(character, bold, typeface);
            kept.appendCodePoint(character);
        }
        return new Fitted(Component.text(kept.append("...").toString(), style), (int) Math.round(used));
    }

    private static Component known(Component text, Key inherited, Map<Key, Typeface> typefaces) {
        Key font = text.style().font() != null ? text.style().font() : inherited;
        Component result = text.children().isEmpty()
                ? text
                : text.children(text.children().stream().map(child -> known(child, font, typefaces)).toList());
        if (!(result instanceof TextComponent literal)) {
            return result;
        }
        Typeface typeface = font == null ? null : typefaces.get(font);
        StringBuilder content = new StringBuilder();
        literal.content().codePoints().forEach(character -> content.appendCodePoint(
                typeface != null
                        ? (typeface.advance(character) != null ? character : '?')
                        : character >= ' ' && character <= '~' || BEYOND_ASCII.indexOf(character) >= 0
                                ? character : '?'));
        return literal.content(content.toString());
    }

    private static double width(Component text, boolean inheritedBold, Key inheritedFont,
            Map<Key, Typeface> typefaces) {
        TextDecoration.State own = text.decoration(TextDecoration.BOLD);
        boolean bold = own == TextDecoration.State.NOT_SET ? inheritedBold : own == TextDecoration.State.TRUE;
        Key font = text.style().font() != null ? text.style().font() : inheritedFont;
        Typeface typeface = font == null ? null : typefaces.get(font);
        if (text instanceof TranslatableComponent unknown) {
            throw new IllegalArgumentException("Cannot measure a translation only the client knows: " + unknown.key());
        }
        double width = text instanceof TextComponent literal
                ? literal.content().codePoints().mapToDouble(character -> advance(character, bold, typeface)).sum()
                : 0;
        for (Component child : text.children()) {
            width += width(child, bold, font, typefaces);
        }
        return width;
    }

    private static void collect(Component text, StringBuilder into) {
        if (text instanceof TextComponent literal) {
            into.append(literal.content());
        }
        text.children().forEach(child -> collect(child, into));
    }
}
