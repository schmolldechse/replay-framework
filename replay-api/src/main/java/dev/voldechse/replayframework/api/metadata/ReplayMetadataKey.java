package dev.voldechse.replayframework.api.metadata;

import dev.voldechse.replayframework.api.document.Codec;
import dev.voldechse.replayframework.api.document.codec.reflect.TypeCodecs;
import dev.voldechse.replayframework.api.document.type.ValueType;
import java.util.Objects;
import net.kyori.adventure.key.Key;

/**
 * Namespaced, typed definition of one custom replay metadata field.
 *
 * <p>A key states what it stores as a {@link ValueType}, which may be a whole tree such as {@code
 * List<Round>} or a record with nested records, lists and maps. Its {@link Codec} converts values
 * to the stored JSON and back. Without a codec one is derived from the type by {@link
 * TypeCodecs#standard()}.</p>
 *
 * <pre>{@code
 * record Round(int number, String winner, List<Kill> kills) {}
 *
 * ReplayMetadataKey<List<Round>> ROUNDS = ReplayMetadataKey.of(
 *         Key.key("my_plugin", "rounds"),
 *         new ValueType<List<Round>>() {},
 *         QueryCapabilities.of(QueryCapabilities.Operation.CONTAINMENT));
 * }</pre>
 *
 * @param <T> Java value type represented by the field
 */
public interface ReplayMetadataKey<T> {
    /**
     * Returns the canonical namespaced field key.
     *
     * @return metadata key
     */
    Key key();

    /**
     * Returns what the field stores, with type arguments.
     *
     * @return value type
     */
    ValueType<T> type();

    /**
     * Returns the codec owned by this metadata key.
     *
     * <p>The codec is part of the key contract so registration, revision persistence and query
     * value binding use the same JSON representation.</p>
     *
     * @return type-specific codec
     */
    Codec<T> codec();

    /**
     * Returns the operations supported for this field.
     *
     * @return immutable query capabilities
     */
    QueryCapabilities queryCapabilities();

    /**
     * Creates a key with its own codec, for example a
     * {@code UnionCodec} of a sealed type or a codec with checks.
     *
     * @param key namespaced field key
     * @param type what the field stores
     * @param codec type-specific codec
     * @param queryCapabilities supported query operations
     * @param <T> Java value type
     * @return metadata key definition
     */
    static <T> ReplayMetadataKey<T> of(
            Key key,
            ValueType<T> type,
            Codec<T> codec,
            QueryCapabilities queryCapabilities) {
        return new DefaultReplayMetadataKey<>(key, type, codec, queryCapabilities);
    }

    /**
     * Creates a key whose codec is derived from the type by
     * {@link TypeCodecs#standard()}: records, enums, common types and
     * {@code Optional}, {@code List}, {@code Set} and {@code Map} of them.
     *
     * @param key namespaced field key
     * @param type what the field stores
     * @param queryCapabilities supported query operations
     * @param <T> Java value type
     * @return metadata key definition
     * @throws IllegalArgumentException when no codec can be derived for the type
     */
    static <T> ReplayMetadataKey<T> of(
            Key key,
            ValueType<T> type,
            QueryCapabilities queryCapabilities) {
        return of(key, type, TypeCodecs.standard().codec(type), queryCapabilities);
    }

    /**
     * Creates a key of a type without type arguments, with its own codec.
     *
     * @param key namespaced field key
     * @param type the type of the value. Primitive types are boxed
     * @param codec type-specific codec
     * @param queryCapabilities supported query operations
     * @param <T> Java value type
     * @return metadata key definition
     */
    static <T> ReplayMetadataKey<T> of(
            Key key,
            Class<T> type,
            Codec<T> codec,
            QueryCapabilities queryCapabilities) {
        return of(key, ValueType.of(type), codec, queryCapabilities);
    }

    /**
     * Creates a key of a type without type arguments, with a derived codec.
     *
     * @param key namespaced field key
     * @param type the type of the value. Primitive types are boxed
     * @param queryCapabilities supported query operations
     * @param <T> Java value type
     * @return metadata key definition
     * @throws IllegalArgumentException when no codec can be derived for the type
     */
    static <T> ReplayMetadataKey<T> of(
            Key key,
            Class<T> type,
            QueryCapabilities queryCapabilities) {
        return of(key, ValueType.of(type), queryCapabilities);
    }
}

final class DefaultReplayMetadataKey<T> implements ReplayMetadataKey<T> {
    private final Key key;
    private final ValueType<T> type;
    private final Codec<T> codec;
    private final QueryCapabilities queryCapabilities;

    DefaultReplayMetadataKey(
            Key key,
            ValueType<T> type,
            Codec<T> codec,
            QueryCapabilities queryCapabilities) {
        this.key = Objects.requireNonNull(key, "key");
        this.type = Objects.requireNonNull(type, "type");
        this.codec = Objects.requireNonNull(codec, "codec");
        this.queryCapabilities = Objects.requireNonNull(queryCapabilities, "queryCapabilities");
    }

    @Override
    public Key key() {
        return key;
    }

    @Override
    public ValueType<T> type() {
        return type;
    }

    @Override
    public Codec<T> codec() {
        return codec;
    }

    @Override
    public QueryCapabilities queryCapabilities() {
        return queryCapabilities;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof ReplayMetadataKey<?> otherKey && key.equals(otherKey.key());
    }

    @Override
    public int hashCode() {
        return key.hashCode();
    }

    @Override
    public String toString() {
        return key.asString();
    }
}
