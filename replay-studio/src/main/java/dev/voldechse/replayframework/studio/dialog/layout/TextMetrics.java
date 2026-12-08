package dev.voldechse.replayframework.studio.dialog.layout;

import java.util.Locale;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.TranslatableComponent;
import net.kyori.adventure.text.format.Style;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.translation.GlobalTranslator;

/**
 * Widths in the client's default font. Translations are resolved for the reader first, as their
 * width differs between languages. Characters outside the table count as 6 units.
 */
final class TextMetrics {

    private TextMetrics() {
    }

    static int advance(int character, boolean bold) {
        int width = switch (character) {
            case 'i', '!', '.', ',', ':', ';', '|', '\'' -> 2;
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

    static Fitted fit(Component text, Locale locale, int limit) {
        Component rendered = GlobalTranslator.render(text, locale);
        int width = width(rendered, false);
        if (width <= limit) {
            return new Fitted(rendered, width);
        }
        // Cutting keeps the outer style only.
        Style style = rendered.style();
        boolean bold = style.decoration(TextDecoration.BOLD) == TextDecoration.State.TRUE;
        StringBuilder plain = new StringBuilder();
        collect(rendered, plain);
        int used = 3 * advance('.', bold);
        StringBuilder kept = new StringBuilder();
        for (int character : plain.codePoints().toArray()) {
            if (used + advance(character, bold) > limit) {
                break;
            }
            used += advance(character, bold);
            kept.appendCodePoint(character);
        }
        return new Fitted(Component.text(kept.append("...").toString(), style), used);
    }

    private static int width(Component text, boolean inheritedBold) {
        TextDecoration.State own = text.decoration(TextDecoration.BOLD);
        boolean bold = own == TextDecoration.State.NOT_SET ? inheritedBold : own == TextDecoration.State.TRUE;
        if (text instanceof TranslatableComponent unknown) {
            throw new IllegalArgumentException("Cannot measure a translation only the client knows: " + unknown.key());
        }
        int width = text instanceof TextComponent literal
                ? literal.content().codePoints().map(character -> advance(character, bold)).sum()
                : 0;
        for (Component child : text.children()) {
            width += width(child, bold);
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
