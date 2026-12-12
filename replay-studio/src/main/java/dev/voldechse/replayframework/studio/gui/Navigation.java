package dev.voldechse.replayframework.studio.gui;

import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import org.bukkit.entity.Player;

/**
 * What a click can do. The screen is drawn anew afterwards, so a handler can also just change
 * the state or act.
 */
public interface Navigation {

    Player player();

    /** Opens another screen above this one; {@link #back} returns here with the state it had. */
    <S> void open(Screen<S> screen);

    /** Replaces this screen by another, which {@link #back} leaves for the one below. */
    <S> void replace(Screen<S> screen);

    /** Returns to the screen below, or closes the first one. */
    void back();

    /** Closes the dialog and forgets all screens. */
    void close();

    /**
     * Waits for work before the screen is drawn again; clicks in the meantime are ignored. The
     * continuation runs on the server thread, and what it does to the navigation counts as part of
     * this click.
     *
     * @param work what to wait for
     * @param then continues with the navigation and the failure, which is null when the work succeeded
     */
    void defer(java.util.concurrent.CompletionStage<?> work,
            java.util.function.BiConsumer<Navigation, Throwable> then);

    /**
     * Makes the handlers that change the state of the screen being drawn, typed to it.
     *
     * @param <S> the screen's state
     */
    @FunctionalInterface
    interface Actions<S> {

        /** An action that replaces the state with what the change makes of it. */
        Consumer<Navigation> change(UnaryOperator<S> change);
    }
}
