package dev.voldechse.replayframework.format.track;

import dev.voldechse.replayframework.api.document.Codec;
import dev.voldechse.replayframework.api.document.codec.Codecs;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/** Validation rules shared by track specifications and their manifest representation. */
public final class TrackValidation {

    /** Longest display label in UTF-8 bytes. */
    static final int MAX_LABEL_LENGTH = 256;
    /** Longest world key in UTF-8 bytes. */
    static final int MAX_WORLD_LENGTH = 256;

    private static final Pattern IDENTIFIER = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");

    /** A UUID in the only spelling a manifest may have, so that equal subjects have equal text. */
    public static final Codec<UUID> CANONICAL_UUID = Codecs.text("canonical UUID", UUID::toString, text -> {
        UUID uuid = UUID.fromString(text);
        if (!uuid.toString().equals(text)) {
            throw new IllegalArgumentException("not canonical: " + text);
        }
        return uuid;
    });

    private TrackValidation() {
    }

    public static String requireWorldKey(String world) {
        Objects.requireNonNull(world, "world");
        if (world.isBlank()) {
            throw new IllegalArgumentException("world must not be blank");
        }
        if (world.getBytes(StandardCharsets.UTF_8).length > MAX_WORLD_LENGTH) {
            throw new IllegalArgumentException("world key is too long");
        }
        return world;
    }

    public static String requireName(String name) {
        Objects.requireNonNull(name, "name");
        if (name.getBytes(StandardCharsets.UTF_8).length > MAX_LABEL_LENGTH) {
            throw new IllegalArgumentException("track name is too long");
        }
        return name;
    }

    public static String requireIdentifier(String value, String what) {
        Objects.requireNonNull(value, what);
        if (!IDENTIFIER.matcher(value).matches()) {
            throw new IllegalArgumentException(what + " is not a namespaced identifier: " + value);
        }
        return value;
    }
}
