package dev.voldechse.replayframework.api.marker;

import dev.voldechse.replayframework.api.document.Codec;
import dev.voldechse.replayframework.api.document.codec.reflect.TypeCodecs;
import dev.voldechse.replayframework.api.document.type.ValueType;
import java.util.Objects;
import net.kyori.adventure.key.Key;

/**
 * A kind of marker and the type of the data it carries.
 *
 * <p>A key is to a marker what a {@code ReplayMetadataKey} is to a replay: it
 * names the kind, fixes the Java type and brings the codec that writes the
 * data. The codec must encode to an object, so that the editor can show its
 * fields. Register a key with {@link MarkerService#register} so that
 * the editor can build a form for it.</p>
 *
 * @param <T> the type of the data
 */
public final class MarkerKey<T> {
    private final Key key;
    private final ValueType<T> type;
    private final Codec<T> codec;

    private MarkerKey(Key key, ValueType<T> type, Codec<T> codec) {
        this.key = Objects.requireNonNull(key, "key");
        this.type = Objects.requireNonNull(type, "type");
        this.codec = Objects.requireNonNull(codec, "codec");
    }

    /**
     * {@return the key}
     *
     * @param key the name of the kind, for example {@code my_plugin:kill}
     * @param type the type of the data
     * @param codec how the data is written. It has to encode to an object
     * @param <T> the type of the data
     */
    public static <T> MarkerKey<T> of(Key key, ValueType<T> type, Codec<T> codec) {
        return new MarkerKey<>(key, type, codec);
    }

    /**
     * {@return the key with the standard codec of the type}
     *
     * @param key the name of the kind
     * @param type the type of the data, a record for instance
     * @param <T> the type of the data
     */
    public static <T> MarkerKey<T> of(Key key, Class<T> type) {
        ValueType<T> valueType = ValueType.of(type);
        return new MarkerKey<>(key, valueType, TypeCodecs.standard().codec(valueType));
    }

    /** {@return the name of the kind} */
    public Key key() {
        return key;
    }

    /** {@return the type of the data} */
    public ValueType<T> type() {
        return type;
    }

    /** {@return how the data is written} */
    public Codec<T> codec() {
        return codec;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof MarkerKey<?> otherKey && key.equals(otherKey.key);
    }

    @Override
    public int hashCode() {
        return key.hashCode();
    }

    @Override
    public String toString() {
        return "MarkerKey[" + key.asString() + "]";
    }
}
