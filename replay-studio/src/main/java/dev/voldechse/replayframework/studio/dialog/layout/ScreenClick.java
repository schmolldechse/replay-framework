package dev.voldechse.replayframework.studio.dialog.layout;

import dev.voldechse.replayframework.studio.dialog.DialogBuilder;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import org.bukkit.entity.Player;

/**
 * A click on a row, and what may follow from it. The screen shown afterwards is drawn anew, so a
 * handler can also just act.
 */
public interface ScreenClick {

    Player player();

    /** Opens another screen; {@link #back} returns here with the same state. */
    <S> void open(Screen<S> screen);

    /** Returns to the previous screen, or closes the first. */
    void back();

    void close();

    /** Leaves the screens for a dialog, such as a form. */
    void show(DialogBuilder<?> dialog);

    /**
     * Changes the state of the screen being drawn, typed to it.
     *
     * @param <S> the screen's state
     */
    @FunctionalInterface
    interface Actions<S> {

        /** An action that replaces the state with what the change makes of it. */
        Consumer<ScreenClick> change(UnaryOperator<S> change);
    }
}
