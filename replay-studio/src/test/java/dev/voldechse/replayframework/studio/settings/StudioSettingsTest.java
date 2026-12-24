package dev.voldechse.replayframework.studio.settings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StudioSettingsTest {

    private static final StudioSettings DEFAULTS = new StudioSettings(Optional.empty(), true);

    @TempDir
    Path directory;

    @Test
    void noFileIsNeeded() {
        assertEquals(DEFAULTS, StudioSettings.load(directory));
    }

    @Test
    void whatTheFileLeavesOutKeepsItsDefault() throws Exception {
        assertEquals(new StudioSettings(Optional.empty(), false),
                load("{\"playback\": {\"markersInOverlay\": false}}"));
        assertEquals(new StudioSettings(Optional.of(URI.create("https://packs.example/own.zip")), true),
                load("{\"resourcePack\": {\"url\": \"https://packs.example/own.zip\"}}"));
    }

    @Test
    void everyMistakeIsReported() {
        assertEquals("""
                config.json has mistakes:
                - resourcePack.sha1: unknown field
                - playback.markersInOverlay: expected boolean, got string
                - playback.markerInOverlay: unknown field""", problem("""
                {
                  "resourcePack": {"sha1": "fa10ee7f"},
                  "playback": {"markersInOverlay": "no", "markerInOverlay": false}
                }"""));
    }

    @Test
    void aPackComesOverHttpsOrFromThisMachine() throws Exception {
        for (String url : new String[] {"https://packs.example/a.zip", "http://localhost:8099/a.zip",
                "http://127.0.0.1:8099/a.zip"}) {
            assertEquals(url, load("{\"resourcePack\": {\"url\": \"" + url + "\"}}").packUrl().orElseThrow().toString());
        }
        for (String url : new String[] {"http://packs.example/a.zip", "https://user@packs.example/a.zip", "a.zip"}) {
            assertEquals("config.json has mistakes:\n- resourcePack.url: must be an https address without credentials"
                    + " or fragment, http is accepted for localhost only",
                    problem("{\"resourcePack\": {\"url\": \"" + url + "\"}}"));
        }
    }

    @Test
    void theDocumentedFileListsEverySettingWithItsDefault() throws Exception {
        String page = Files.readString(Path.of("..", "docs", "installation.md"));
        Matcher example = Pattern.compile("```json\\R(\\{\\s*\"resourcePack\".*?)```", Pattern.DOTALL).matcher(page);
        example.find();

        assertEquals(DEFAULTS, load(example.group(1)));
        StudioSettings.SCHEMA.sections().forEach((name, section) -> section.fields().forEach(field ->
                assertEquals(true, example.group(1).contains("\"" + field.name() + "\""), name + "." + field.name())));
    }

    private String problem(String file) {
        return assertThrows(IllegalArgumentException.class, () -> load(file)).getMessage();
    }

    private StudioSettings load(String file) throws IOException {
        Files.writeString(directory.resolve(StudioSettings.FILE), file);
        return StudioSettings.load(directory);
    }
}
