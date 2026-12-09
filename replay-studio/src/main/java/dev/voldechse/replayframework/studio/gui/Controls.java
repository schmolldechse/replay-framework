package dev.voldechse.replayframework.studio.gui;

import io.papermc.paper.registry.data.dialog.input.DialogInput;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentLike;

/**
 * The client's own inputs and buttons below the panel of a screen.
 *
 * <p>Entered values reach the server only with one of these buttons. A click on a row of the
 * panel draws the screen anew, and text that was only typed is lost.
 */
public final class Controls {

    /** A button below the panel. */
    record Action(Component label, ButtonStyle style, String icon, BiConsumer<Navigation, Entered> handler) {
    }

    private final int width;
    final List<DialogInput> inputs = new ArrayList<>();
    final List<Action> buttons = new ArrayList<>();

    Controls(int width) {
        this.width = width;
    }

    /** A text field as wide as the buttons, filled with the initial value. */
    public Controls textInput(String key, ComponentLike label, String initial, int maxLength) {
        return input(DialogInput.text(key, label.asComponent()).initial(initial).width(width)
                .maxLength(maxLength).build());
    }

    /** Any other input of Paper. */
    public Controls input(DialogInput input) {
        inputs.add(input);
        return this;
    }

    /** A button that sees the entered values. The screen is drawn again after it. */
    public Controls button(ComponentLike label, ButtonStyle style, BiConsumer<Navigation, Entered> handler) {
        return button(label, style, null, handler);
    }

    /** The same with an icon of the pack in front of the text, which is the image {@code bi_<icon>}. */
    public Controls button(ComponentLike label, ButtonStyle style, String icon,
            BiConsumer<Navigation, Entered> handler) {
        buttons.add(new Action(label.asComponent(), style, icon, handler));
        return this;
    }
}
