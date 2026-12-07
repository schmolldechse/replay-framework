package dev.voldechse.replayframework.studio.i18n;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.voldechse.replayframework.studio.message.Messages;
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
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.translation.GlobalTranslator;
import org.junit.jupiter.api.Test;

class StudioTranslationsTest {

    private static final Pattern KEY = Pattern.compile("\"(studio[.][a-z0-9_.]+)\"");
    private static final Pattern TAG = Pattern.compile("<(?!/)([a-z_]+)>");
    private static final Set<String> STYLES = Set.of("hl", "muted");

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
    void argumentsAreFilledInInTheLanguageOfTheReader() {
        try (StudioTranslations ignored = StudioTranslations.register()) {
            var text = Messages.text("studio.playback.speed", Messages.arg("speed", "<red>2"));

            assertEquals("Speed set to <red>2x.", plain(GlobalTranslator.render(text, Locale.US)));
            assertEquals("Geschwindigkeit auf <red>2x gesetzt.",
                    plain(GlobalTranslator.render(text, Locale.GERMANY)));
            assertEquals("Speed set to <red>2x.", plain(GlobalTranslator.render(text, Locale.FRANCE)));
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

    private static String plain(net.kyori.adventure.text.Component component) {
        return PlainTextComponentSerializer.plainText().serialize(component);
    }
}
