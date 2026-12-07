package dev.voldechse.replayframework.studio.i18n;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.translation.Argument;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.translation.GlobalTranslator;
import org.junit.jupiter.api.Test;

class StudioTranslationsTest {

    private static final Pattern KEY = Pattern.compile("\"(replay-studio[.][a-z0-9_.-]+)\"");
    private static final Pattern TAG = Pattern.compile("<(?!/)([a-z_]+)>");
    private static final Pattern OWN_COLOR = Pattern.compile(
            "<(#|color|c:|colour|black|dark_|gray|grey|white|red|green|blue|yellow|gold|aqua|light_)");
    private static final Set<String> STYLES = Set.of(
            "prefix", "highlight", "muted", "success", "warning", "error", "button", "newline");
    private static final Pattern SCHEME = Pattern.compile(
            "replay-studio[.][a-z]+(-[a-z]+)*[.][a-z]+(-[a-z]+)*[.]"
                    + "(message|warning|error|button|hover|title|subtitle|item|console)");

    @Test
    void everyLanguageHasTheSameKeysAndArguments() {
        ResourceBundle english = StudioTranslations.bundle(Locale.ENGLISH);
        for (Locale language : StudioTranslations.LANGUAGES) {
            ResourceBundle other = StudioTranslations.bundle(language);
            assertEquals(new TreeSet<>(english.keySet()), new TreeSet<>(other.keySet()), language.toString());
            for (String key : english.keySet()) {
                assertEquals(arguments(english.getString(key)), arguments(other.getString(key)), key);
            }
        }
    }

    @Test
    void theCodeAndTheBundlesNameTheSameKeys() throws IOException {
        Set<String> used = new TreeSet<>();
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
                Matcher matcher = KEY.matcher(Files.readString(file));
                while (matcher.find()) {
                    used.add(matcher.group(1));
                }
            }
        }

        assertEquals(used, new TreeSet<>(StudioTranslations.bundle(Locale.ENGLISH).keySet()));
    }

    @Test
    void keysFollowTheSchemeAndTextsUseNoColorsOfTheirOwn() {
        for (Locale language : StudioTranslations.LANGUAGES) {
            ResourceBundle bundle = StudioTranslations.bundle(language);
            for (String key : bundle.keySet()) {
                assertTrue(SCHEME.matcher(key).matches(), key);
                assertFalse(OWN_COLOR.matcher(bundle.getString(key)).find(), key);
            }
        }
    }

    @Test
    void argumentsAreFilledInAsTextInTheLanguageOfTheReader() {
        try (StudioTranslations ignored = StudioTranslations.register()) {
            var text = Component.translatable(
                    "replay-studio.playback.speed-changed.message", Argument.string("speed", "<error>2"));

            assertEquals("Replay » Speed set to <error>2x.", plain(GlobalTranslator.render(text, Locale.US)));
            assertEquals("Replay » Geschwindigkeit auf <error>2x gesetzt.",
                    plain(GlobalTranslator.render(text, Locale.GERMANY)));
            assertEquals("Replay » Speed set to <error>2x.", plain(GlobalTranslator.render(text, Locale.FRANCE)));
        }
    }

    private static Set<String> arguments(String message) {
        Set<String> names = new TreeSet<>();
        Matcher matcher = TAG.matcher(message);
        while (matcher.find()) {
            if (!STYLES.contains(matcher.group(1))) {
                names.add(matcher.group(1));
            }
        }
        return names;
    }

    private static String plain(Component component) {
        return PlainTextComponentSerializer.plainText().serialize(component);
    }
}
