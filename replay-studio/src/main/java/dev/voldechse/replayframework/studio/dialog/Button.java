package dev.voldechse.replayframework.studio.dialog;

import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import java.net.URI;
import java.util.Objects;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentLike;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.entity.Player;

/**
 * A button and what it does. Immutable: {@link #tooltip} and {@link #width} return a new button.
 */
public final class Button {

    private final Component label;
    private final Component tooltip;
    private final int width;
    private final DialogAction action;

    private Button(Component label, Component tooltip, int width, DialogAction action) {
        this.label = label;
        this.tooltip = tooltip;
        this.width = width;
        this.action = action;
    }

    private static Button of(ComponentLike label, DialogAction action) {
        return new Button(Objects.requireNonNull(label, "label").asComponent(), null, 150, action);
    }

    /** A button that only does what the dialog does after any click, usually closing it. */
    public static Button close(ComponentLike label) {
        return of(label, null);
    }

    /** Runs code on the server. */
    public static Button run(ComponentLike label, Consumer<Click> handler) {
        Objects.requireNonNull(handler, "handler");
        return of(label, DialogAction.customClick(
                (response, audience) -> {
                    if (audience instanceof Player player) {
                        handler.accept(new Click(player, response));
                    }
                },
                ClickCallback.Options.builder().uses(ClickCallback.UNLIMITED_USES).build()));
    }

    /** Runs a command as the player; {@code $(key)} is replaced by the value of that input. */
    public static Button command(ComponentLike label, String template) {
        return of(label, DialogAction.commandTemplate(template));
    }

    /** Opens a link after the client's confirmation. */
    public static Button link(ComponentLike label, URI address) {
        return event(label, ClickEvent.openUrl(address.toString()));
    }

    /** Copies text to the clipboard. */
    public static Button copy(ComponentLike label, String text) {
        return event(label, ClickEvent.copyToClipboard(text));
    }

    /** Any other click event the client understands. */
    public static Button event(ComponentLike label, ClickEvent<?> event) {
        return of(label, DialogAction.staticAction(event));
    }

    /** Shown while the player points at the button. */
    public Button tooltip(ComponentLike text) {
        return new Button(label, text.asComponent(), width, action);
    }

    /** Width in GUI units, 1 to 1024. */
    public Button width(int units) {
        return new Button(label, tooltip, units, action);
    }

    ActionButton build() {
        return ActionButton.create(label, tooltip, width, action);
    }
}
