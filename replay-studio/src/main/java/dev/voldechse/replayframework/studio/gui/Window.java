package dev.voldechse.replayframework.studio.gui;

import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import java.util.List;
import java.util.function.BiConsumer;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;

/**
 * A drawn screen as the client shows it.
 *
 * @param leave the button at the lower edge. It is always visible, and the escape key presses it
 * @param buttons below the panel, where a small window has to scroll to them
 * @param columns number of buttons next to each other
 */
record Window(Component title, Component body, int bodyWidth, List<DialogInput> inputs, List<Button> buttons, Button leave,
              int buttonWidth, int columns) {

    /** A button with what it does with the entered values. */
    record Button(Component label, BiConsumer<Player, DialogResponseView> press) {
    }

    /** Puts a window on the display of a player. */
    @FunctionalInterface
    interface Display {

        void show(Player player, Window window);
    }
}
