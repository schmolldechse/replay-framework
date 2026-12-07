package dev.voldechse.replayframework.studio.message;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentLike;

/** A command argument that cannot be used, with the translated reason. */
public final class InvalidArgument extends IllegalArgumentException {

    private final transient Component reason;

    public InvalidArgument(String key, ComponentLike... arguments) {
        super(key);
        this.reason = Messages.text(key, arguments);
    }

    public Component reason() {
        return reason;
    }
}
