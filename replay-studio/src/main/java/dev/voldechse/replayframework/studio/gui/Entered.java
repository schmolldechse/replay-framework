package dev.voldechse.replayframework.studio.gui;

import io.papermc.paper.dialog.DialogResponseView;

/** The values the player had entered when a button was clicked. */
public final class Entered {

    private final DialogResponseView response;

    Entered(DialogResponseView response) {
        this.response = response;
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
}
