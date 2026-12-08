package dev.voldechse.replayframework.studio.dialog.layout;

import net.kyori.adventure.text.format.TextColor;

/**
 * The colours of texts that name none of their own.
 *
 * @param text headers, plain text and selected rows
 * @param clickable rows that can be clicked and are not selected
 */
public record Theme(TextColor text, TextColor clickable) {

    public static Theme standard() {
        return new Theme(TextColor.color(0xF0EFEC), TextColor.color(0x98968F));
    }
}
