package dev.voldechse.replayframework.studio.command.argument;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentLike;

/** A command argument that cannot be used, with the translated reason. */
public final class InvalidArgument extends IllegalArgumentException {

    private final transient Component reason;

    /**
     * @param key translation key of the reason
     * @param arguments arguments of the translation
     */
    public InvalidArgument(String key, ComponentLike... arguments) {
        super(key);
        this.reason = Component.translatable(key, arguments);
    }

    /** @return the translated reason */
    public Component reason() {
        return reason;
    }
}
