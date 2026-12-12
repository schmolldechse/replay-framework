package dev.voldechse.replayframework.studio.ui;

import java.util.Optional;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.minimessage.tag.standard.StandardTags;

/**
 * Reads the colour of a marker from its style. The style is MiniMessage text, but only the tags
 * that colour (colours, gradients, rainbow, transition) are read; any other tag stays plain text,
 * so that a style from the editor can never run a click or a selector.
 */
final class MarkerStyle {
    /** The colour of a marker without a style. */
    static final TextColor DEFAULT = TextColor.color(0xF0EFEC);

    private static final MiniMessage MINI = MiniMessage.builder()
            .tags(TagResolver.resolver(
                    StandardTags.color(), StandardTags.gradient(), StandardTags.rainbow(), StandardTags.transition()))
            .build();

    private MarkerStyle() {
    }

    /** @return the first colour of the style, or {@link #DEFAULT} */
    static TextColor color(Optional<String> style) {
        if (style.isEmpty()) {
            return DEFAULT;
        }
        try {
            return first(MINI.deserialize(style.get() + "x")).orElse(DEFAULT);
        } catch (RuntimeException unreadable) {
            return DEFAULT;
        }
    }

    private static Optional<TextColor> first(Component component) {
        if (component.color() != null) {
            return Optional.of(component.color());
        }
        for (Component child : component.children()) {
            Optional<TextColor> found = first(child);
            if (found.isPresent()) {
                return found;
            }
        }
        return Optional.empty();
    }
}
