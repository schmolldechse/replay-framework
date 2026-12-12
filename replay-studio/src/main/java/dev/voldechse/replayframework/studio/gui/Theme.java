package dev.voldechse.replayframework.studio.gui;

import net.kyori.adventure.text.format.TextColor;

/**
 * The colours of texts that name none of their own.
 *
 * @param text plain text
 * @param clickable text that can be clicked
 */
public record Theme(TextColor text, TextColor clickable) {

    public Theme {
        java.util.Objects.requireNonNull(text, "text");
        java.util.Objects.requireNonNull(clickable, "clickable");
    }
}
