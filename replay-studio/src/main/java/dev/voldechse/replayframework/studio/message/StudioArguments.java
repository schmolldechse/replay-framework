package dev.voldechse.replayframework.studio.message;

import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentLike;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.translation.Argument;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/** Arguments of translations that take more than a value. */
public final class StudioArguments {

    private StudioArguments() {
    }

    /**
     * An ID: a player sees its start, reads all of it on hover and copies it
     * with a click; anyone else gets all of it.
     *
     * @param name the argument's name in the bundle
     * @param sender who reads it
     * @param id the ID
     * @return the argument
     */
    public static ComponentLike id(String name, CommandSender sender, UUID id) {
        String full = id.toString();
        if (!(sender instanceof Player)) {
            return Argument.string(name, full);
        }
        return Argument.component(name, Component.text(full.substring(0, 8))
                .decorate(TextDecoration.UNDERLINED)
                .clickEvent(ClickEvent.copyToClipboard(full))
                .hoverEvent(HoverEvent.showText(Component.translatable(
                        "replay-studio.common.copy-id.hover", Argument.string("id", full)))));
    }
}
