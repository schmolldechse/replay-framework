package dev.voldechse.replayframework.api.marker;

import dev.voldechse.replayframework.api.document.node.Document;
import org.jspecify.annotations.Nullable;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import net.kyori.adventure.key.Key;

/**
 * A point on the timeline of a replay, with data of a kind a plugin chose.
 *
 * @param at the time since the start of the recording
 * @param type the kind of the marker, see {@link MarkerKey}
 * @param data what the kind carries; empty for {@link ReplayMarkers#PLAIN}
 * @param style how the marker looks in the playback overlay, a MiniMessage text
 *     of which the first colour is used
 */
public record Marker(Duration at, Key type, Document data, Optional<String> style) {
    /** The longest style. */
    public static final int MAX_STYLE_LENGTH = 256;

    /** Validates the position, the data and the length of the style. */
    public Marker {
        Objects.requireNonNull(at, "at");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(data, "data");
        Objects.requireNonNull(style, "style");
        if (at.isNegative()) {
            throw new IllegalArgumentException("at must not be negative");
        }
        if (style.isPresent() && style.get().length() > MAX_STYLE_LENGTH) {
            throw new IllegalArgumentException("style must not be longer than " + MAX_STYLE_LENGTH);
        }
        for (String reserved : ReplayMarkers.RESERVED_FIELDS) {
            if (data.contains(reserved)) {
                throw new IllegalArgumentException("data must not use the field " + reserved);
            }
        }
    }

    /**
     * {@return the marker}
     *
     * @param at the time
     * @param key the kind
     * @param value what the kind carries
     * @param style how it looks, or {@code null} for the default
     * @param <T> the type of the data
     */
    public static <T> Marker of(Duration at, MarkerKey<T> key, T value, @Nullable String style) {
        Objects.requireNonNull(key, "key");
        if (!(key.codec().encode(value) instanceof Document data)) {
            throw new IllegalArgumentException("the codec of " + key.key().asString() + " must encode an object");
        }
        return new Marker(at, key.key(), data, Optional.ofNullable(style));
    }

    /**
     * {@return the data, empty when the marker is of another kind}
     *
     * @param key the kind this marker should have
     * @param <T> the type of the data
     */
    public <T> Optional<T> data(MarkerKey<T> key) {
        Objects.requireNonNull(key, "key");
        if (!type.equals(key.key())) {
            return Optional.empty();
        }
        return Optional.ofNullable(key.codec().decode(data));
    }
}
