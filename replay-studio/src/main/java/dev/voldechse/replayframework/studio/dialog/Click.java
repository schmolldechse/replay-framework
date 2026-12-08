package dev.voldechse.replayframework.studio.dialog;

import io.papermc.paper.dialog.DialogResponseView;
import java.util.Objects;
import org.bukkit.entity.Player;

/** A click on a button of a dialog, with the values the player had entered. */
public final class Click {

    private final Player player;
    private final DialogResponseView response;

    Click(Player player, DialogResponseView response) {
        this.player = Objects.requireNonNull(player, "player");
        this.response = Objects.requireNonNull(response, "response");
    }

    /** The player who clicked. */
    public Player player() {
        return player;
    }

    /** The value of a text input or choice, or an empty string. */
    public String text(String key) {
        String value = response.getText(key);
        return value == null ? "" : value;
    }

    /** The value of a toggle, or false. */
    public boolean bool(String key) {
        return Boolean.TRUE.equals(response.getBoolean(key));
    }

    /** The value of a slider, or zero. */
    public float number(String key) {
        Float value = response.getFloat(key);
        return value == null ? 0 : value;
    }

    /** Closes the dialog. */
    public void close() {
        player.closeDialog();
    }

    /** Everything Paper reports about the input. */
    public DialogResponseView response() {
        return response;
    }
}
