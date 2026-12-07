package dev.voldechse.replayframework.studio.i18n;

import dev.voldechse.replayframework.studio.message.StudioStyle;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.PropertyResourceBundle;
import java.util.ResourceBundle;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.minimessage.translation.MiniMessageTranslationStore;
import net.kyori.adventure.translation.GlobalTranslator;

/**
 * The texts of Replay Studio: one MiniMessage bundle per language in
 * {@code lang/}, English being the fallback, styled with the tags of
 * {@link StudioStyle}. Keys are
 * {@code replay-studio.<area>.<subject>.<role>}.
 */
public final class StudioTranslations implements AutoCloseable {

    /** The languages with a bundle; the first one is the fallback. */
    public static final List<Locale> LANGUAGES = List.of(Locale.ENGLISH, Locale.GERMAN);

    private final MiniMessageTranslationStore store;

    private StudioTranslations(MiniMessageTranslationStore store) {
        this.store = store;
    }

    /**
     * Loads the bundles and makes them known to Adventure, which translates
     * everything sent to a client into the client's language.
     *
     * @return the registration, to be closed when the plugin stops
     */
    public static StudioTranslations register() {
        MiniMessageTranslationStore store =
                MiniMessageTranslationStore.create(Key.key("replaystudio", "translations"), StudioStyle.miniMessage());
        store.defaultLocale(Locale.ENGLISH);
        for (Locale language : LANGUAGES) {
            store.registerAll(language, bundle(language), false);
        }
        GlobalTranslator.translator().addSource(store);
        return new StudioTranslations(store);
    }

    /**
     * The bundle of a language.
     *
     * @param language one of {@link #LANGUAGES}
     * @return its keys and MiniMessage texts
     */
    public static ResourceBundle bundle(Locale language) {
        String resource = "/lang/" + language.getLanguage() + ".properties";
        try (Reader reader = new InputStreamReader(
                Objects.requireNonNull(StudioTranslations.class.getResourceAsStream(resource), resource),
                StandardCharsets.UTF_8)) {
            return new PropertyResourceBundle(reader);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    @Override
    public void close() {
        GlobalTranslator.translator().removeSource(store);
    }
}
