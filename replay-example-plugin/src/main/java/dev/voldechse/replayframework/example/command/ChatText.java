package dev.voldechse.replayframework.example.command;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;

/** The chat style shared by the Example commands that hand out links. */
public final class ChatText {

    private static final TextColor ACCENT = TextColor.color(0xA5A0F5);
    private static final TextColor WARNING = TextColor.color(0xFAB219);

    private ChatText() {
    }

    /**
     * The start of a chat line; what is appended is white.
     *
     * @return the prefix
     */
    public static Component prefix() {
        return Component.text("Replay » ", ACCENT, TextDecoration.BOLD)
                .append(Component.empty().color(NamedTextColor.WHITE));
    }

    /**
     * A clickable word with an explanation on hover.
     *
     * @param label the word
     * @param click what a click does
     * @param hover the explanation
     * @return the button
     */
    public static Component button(String label, ClickEvent click, String hover) {
        return Component.text("[" + label + "]", ACCENT)
                .decorate(TextDecoration.UNDERLINED)
                .clickEvent(click)
                .hoverEvent(HoverEvent.showText(Component.text(hover)));
    }

    /**
     * Text that warns.
     *
     * @param text the warning
     * @return the text in the warning color
     */
    public static Component warning(String text) {
        return Component.text(text, WARNING);
    }
}
