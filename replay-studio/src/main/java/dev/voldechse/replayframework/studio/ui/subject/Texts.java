package dev.voldechse.replayframework.studio.ui.subject;

import java.util.Locale;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentLike;
import net.kyori.adventure.translation.GlobalTranslator;

/** The texts of the views, in the language of the viewer. */
final class Texts {
    private Texts() {
    }

    static Component line(Locale locale, String key, ComponentLike... arguments) {
        return GlobalTranslator.render(Component.translatable(key, arguments), locale);
    }

    static String format(double value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }

    /** The client's own name of an entity or block type. */
    static Component typeName(String category, Key key) {
        return Component.translatable(category + "." + key.namespace() + "." + key.value());
    }
}
