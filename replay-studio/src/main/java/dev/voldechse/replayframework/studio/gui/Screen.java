package dev.voldechse.replayframework.studio.gui;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import net.kyori.adventure.text.ComponentLike;
import org.bukkit.entity.Player;

/**
 * One screen: a title, a panel with rows, and the client's inputs and buttons below it. A screen
 * holds no state of its own. Each player's state is passed in, so one instance serves everybody.
 *
 * @param <S> the state, best an immutable record
 */
public interface Screen<S> {

    /** The state a newly opened screen starts with. */
    S initialState(Player player);

    /**
     * Fetches what {@link #render} needs. Called off the server thread before every drawing, so
     * it may block. The result replaces the state.
     */
    default CompletionStage<S> load(S state) {
        return CompletableFuture.completedFuture(state);
    }

    /** The dialog's title. */
    ComponentLike title(S state);

    /** Name of the layout to draw on. */
    String layout(S state);

    /** Draws the state onto the regions of the layout. */
    void render(S state, Canvas canvas, Navigation.Actions<S> actions);

    /** Adds the inputs and buttons below the panel. Adds nothing by default. */
    default void controls(S state, Controls controls, Navigation.Actions<S> actions) {
    }

    /**
     * The label of the button at the lower edge. It returns to the screen below, or closes the first one, like
     * {@link Navigation#back}. A screen needs no other button for that.
     */
    ComponentLike leaveLabel(S state);
}
