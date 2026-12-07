package dev.voldechse.replayframework.studio.message;

import java.util.Locale;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentLike;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.translation.Argument;
import net.kyori.adventure.translation.GlobalTranslator;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/**
 * How Replay Studio talks. Texts stay neutral; color is left to the mark
 * after the prefix, which tells the kind of message, and to what can be
 * clicked. The console reads English and gets no prefix.
 */
public final class Messages {

    private static final TextColor ACCENT = TextColor.color(0xA5A0F5);
    private static final TextColor SUCCESS = TextColor.color(0x0CA30C);
    private static final TextColor WARNING = TextColor.color(0xFAB219);
    private static final TextColor FAILURE = TextColor.color(0xD03B3B);
    private static final TextColor MUTED = TextColor.color(0x98968F);

    /** The kind of a message. */
    public enum Kind {
        INFO(MUTED), SUCCESS(Messages.SUCCESS), WARNING(Messages.WARNING), ERROR(FAILURE);

        private final TextColor mark;

        Kind(TextColor mark) {
            this.mark = mark;
        }
    }

    private Messages() {
    }

    /** A named argument of a translation, used in a bundle as {@code <name>}. Its text is never parsed. */
    public static ComponentLike arg(String name, Object value) {
        Component component = value instanceof ComponentLike like
                ? like.asComponent()
                : Component.text(String.valueOf(value));
        return Argument.component(name, component);
    }

    /** A translated text, without prefix. */
    public static Component text(String key, ComponentLike... arguments) {
        return Component.translatable(key, arguments);
    }

    /** A chat line for a sender: prefixed for a player, plain English for anyone else. */
    public static Component line(CommandSender sender, Kind kind, String key, ComponentLike... arguments) {
        return line(sender instanceof Player, kind, text(key, arguments));
    }

    /** A chat line around a composed body. */
    public static Component line(boolean player, Kind kind, Component body) {
        if (!player) {
            return english(body);
        }
        return Component.empty()
                .append(Component.text("Replay ", ACCENT))
                .append(Component.text("» ", kind.mark))
                .append(body);
    }

    public static void info(CommandSender sender, String key, ComponentLike... arguments) {
        sender.sendMessage(line(sender, Kind.INFO, key, arguments));
    }

    public static void success(CommandSender sender, String key, ComponentLike... arguments) {
        sender.sendMessage(line(sender, Kind.SUCCESS, key, arguments));
    }

    public static void error(CommandSender sender, String key, ComponentLike... arguments) {
        sender.sendMessage(line(sender, Kind.ERROR, key, arguments));
    }

    /** A further line of a message, such as one entry of a list. */
    public static void detail(CommandSender sender, String key, ComponentLike... arguments) {
        Component body = text(key, arguments);
        sender.sendMessage(sender instanceof Player ? body : english(body));
    }

    /** A clickable word with an explanation on hover. */
    public static Component button(String labelKey, ClickEvent click, Component hover) {
        return Component.text("[", ACCENT)
                .append(text(labelKey))
                .append(Component.text("]"))
                .decorate(TextDecoration.UNDERLINED)
                .clickEvent(click)
                .hoverEvent(HoverEvent.showText(hover));
    }

    /**
     * An ID: a player sees its start, reads all of it on hover and copies it
     * with a click; the console gets all of it.
     */
    public static Component id(CommandSender sender, UUID id) {
        String full = id.toString();
        if (!(sender instanceof Player)) {
            return Component.text(full);
        }
        return Component.text(full.substring(0, 8), NamedTextColor.WHITE)
                .decorate(TextDecoration.UNDERLINED)
                .clickEvent(ClickEvent.copyToClipboard(full))
                .hoverEvent(HoverEvent.showText(text("studio.id.copy", arg("id", full))));
    }

    /** The text in a player's language, for items and inventory titles, which are not translated on sending. */
    public static Component render(Player player, Component component) {
        return GlobalTranslator.render(component, player.locale())
                .decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    /** The text in English, for the console and the server log. */
    public static Component english(Component component) {
        return GlobalTranslator.render(component, Locale.ENGLISH);
    }
}
