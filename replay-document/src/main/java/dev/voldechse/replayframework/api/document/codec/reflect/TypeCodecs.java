package dev.voldechse.replayframework.api.document.codec.reflect;

import dev.voldechse.replayframework.api.document.Codec;
import dev.voldechse.replayframework.api.document.type.ValueType;
import java.lang.reflect.Type;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Derives codecs from Java types: records, enums, the types of
 * {@link dev.voldechse.replayframework.api.document.codec.Codecs}, and
 * {@code Optional}, {@code List}, {@code Set} and {@code Map} of them, nested
 * to any depth.
 *
 * <pre>{@code
 * Codec<MatchSummary> summary = TypeCodecs.standard().codec(MatchSummary.class);
 * Codec<List<Round>> rounds = TypeCodecs.standard().codec(new ValueType<List<Round>>() {});
 *
 * TypeCodecs custom = TypeCodecs.builder().codec(Money.class, MONEY).strict().build();
 * }</pre>
 *
 * <p>The rules for records are those of {@link RecordCodec}. Codecs are
 * cached per type: asking twice for the same type returns the same codec.
 * Thread-safe.</p>
 */
public final class TypeCodecs {

    private static final TypeCodecs STANDARD = new TypeCodecs(Map.of(), false);

    private final Map<Class<?>, Codec<?>> custom;
    private final boolean strict;
    private final Map<Type, Codec<?>> cache = new ConcurrentHashMap<>();

    private TypeCodecs(Map<Class<?>, Codec<?>> custom, boolean strict) {
        this.custom = custom;
        this.strict = strict;
    }

    /** @return the built-in types only; records ignore unknown keys */
    public static TypeCodecs standard() {
        return STANDARD;
    }

    /** @return a builder for further types or strict records */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * @param type the type, with its type arguments
     * @param <T> the type
     * @return its codec, the same instance on every call
     * @throws IllegalArgumentException when the type or a part of it is not supported
     */
    @SuppressWarnings("unchecked")
    public <T> Codec<T> codec(ValueType<T> type) {
        Objects.requireNonNull(type, "type");
        return (Codec<T>) cache.computeIfAbsent(type.type(), this::resolve);
    }

    /**
     * @param type a class without type arguments; primitives are boxed
     * @param <T> the type
     * @return its codec, the same instance on every call
     * @throws IllegalArgumentException when the type or a part of it is not supported
     */
    public <T> Codec<T> codec(Class<T> type) {
        return codec(ValueType.of(type));
    }

    /**
     * @param type a record class
     * @param <T> the record type
     * @return its codec, the same instance on every call
     * @throws IllegalArgumentException when a component is not supported
     */
    @SuppressWarnings("unchecked")
    public <T extends Record> RecordCodec<T> record(Class<T> type) {
        if (codec(type) instanceof RecordCodec<?> record) {
            return (RecordCodec<T>) record;
        }
        throw new IllegalArgumentException(type.getName() + " has a registered codec that is not a RecordCodec");
    }

    private Codec<?> resolve(Type type) {
        return new TypeResolver(custom, strict).codec(type);
    }

    /** Configures {@link TypeCodecs}. Not thread-safe. */
    public static final class Builder {

        private final Map<Class<?>, Codec<?>> codecs = new LinkedHashMap<>();
        private boolean strict;

        private Builder() {
        }

        /**
         * Uses a codec for a type wherever it appears: as the type itself,
         * inside collections and in record components. Takes precedence over
         * the built-in codecs.
         *
         * @param type the type
         * @param codec its codec
         * @param <V> the type
         * @return this builder
         */
        public <V> Builder codec(Class<V> type, Codec<V> codec) {
            codecs.put(Objects.requireNonNull(type, "type"), Objects.requireNonNull(codec, "codec"));
            return this;
        }

        /** @return this builder; records then reject unknown keys */
        public Builder strict() {
            this.strict = true;
            return this;
        }

        /** @return the codecs */
        public TypeCodecs build() {
            return new TypeCodecs(Map.copyOf(codecs), strict);
        }
    }
}
