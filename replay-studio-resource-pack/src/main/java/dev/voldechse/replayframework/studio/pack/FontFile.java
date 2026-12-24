package dev.voldechse.replayframework.studio.pack;

import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** A font definition of the pack ({@code assets/<namespace>/font/<name>.json}): a list of providers. */
final class FontFile {

    private final List<Object> providers = new ArrayList<>();

    /** One image as one glyph. {@code file} is a namespaced texture path. */
    FontFile bitmap(String file, int ascent, int height, int character) {
        providers.add(new Bitmap("bitmap", file, ascent, height, List.of(Character.toString(character))));
        return this;
    }

    /** Glyphs that only move the pen, by units. */
    FontFile space(Map<Integer, Double> advances) {
        Map<String, Double> byCharacter = new LinkedHashMap<>();
        advances.forEach((character, advance) -> byCharacter.put(Character.toString(character), advance));
        providers.add(new Space("space", byCharacter));
        return this;
    }

    /** A TrueType or OpenType font. {@code file} is a namespaced path below {@code font/}. */
    FontFile ttf(String file, double size, double oversample, int[] shift) {
        providers.add(new Ttf("ttf", file, size, oversample, shift));
        return this;
    }

    void write(Path file) throws IOException {
        Files.createDirectories(file.getParent());
        String json = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()
                .toJson(Map.of("providers", providers));
        Files.writeString(file, json + "\n", StandardCharsets.UTF_8);
    }

    private record Bitmap(String type, String file, int ascent, int height, List<String> chars) {
    }

    private record Space(String type, Map<String, Double> advances) {
    }

    private record Ttf(String type, String file, double size, double oversample, int[] shift) {
    }
}
