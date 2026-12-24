package dev.voldechse.replayframework.studio.gui;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.util.List;
import net.kyori.adventure.text.event.ClickCallback;
import org.bukkit.entity.Player;

/**
 * Shows windows as dialogs of the client. A dialog stays open after a click, because the next one replaces it.
 * That holds for the button that leaves it too, so the server has to close the last dialog.
 */
final class DialogDisplay implements Window.Display {

    @Override
    public void show(Player player, Window window) {
        List<ActionButton> buttons = window.buttons().stream().map(button -> button(button, window.buttonWidth())).toList();
        ActionButton leave = button(window.leave(), window.buttonWidth());
        DialogBase base = DialogBase.create(window.title(), null, true, false, DialogBase.DialogAfterAction.NONE,
                List.of(DialogBody.plainMessage(window.body(), window.bodyWidth())), window.inputs());
        DialogType type = buttons.isEmpty() ? DialogType.notice(leave) : DialogType.multiAction(buttons, leave, window.columns());
        player.showDialog(Dialog.create(factory -> factory.empty().base(base).type(type)));
    }

    private static ActionButton button(Window.Button button, int width) {
        return ActionButton.create(button.label(), null, width, DialogAction.customClick((response, audience) -> {
            if (audience instanceof Player clicked) {
                button.press().accept(clicked, response);
            }
        }, ClickCallback.Options.builder().uses(ClickCallback.UNLIMITED_USES).build()));
    }
}
