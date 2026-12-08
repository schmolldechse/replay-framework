package dev.voldechse.replayframework.studio.dialog.layout;

import net.kyori.adventure.text.ComponentLike;
import org.bukkit.entity.Player;

/**
 * One screen of a layout. A screen holds no state of its own: each player's state is passed in,
 * so one instance serves everybody.
 *
 * @param <S> the state, best an immutable record
 */
public interface Screen<S> {

    /** The state a newly opened screen starts with. */
    S initialState(Player player);

    /** The dialog's title. */
    ComponentLike title(S state);

    /** The label of the button below the panel, which closes the screens. */
    ComponentLike closeLabel(S state);

    /** Draws the state; called again after every click. */
    void render(S state, Canvas canvas, ScreenClick.Actions<S> actions);
}
