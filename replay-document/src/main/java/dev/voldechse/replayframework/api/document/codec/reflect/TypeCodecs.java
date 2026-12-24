package dev.voldechse.replayframework.api.document.codec.reflect;

import dev.voldechse.replayframework.api.document.Codec;
import dev.voldechse.replayframework.api.document.type.ValueType;
import java.lang.reflect.Type;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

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
 * <p>The rules for records are those of {@link RecordCodec}. Every call derives
 * a new codec, so keep the one you use. Nothing is cached, because a cache would
 * keep the classes of a disabled plugin reachable. Thread-safe.</p>
 */
public final class TypeCodecs {

    private static final TypeCodecs STANDARD = new TypeCodecs(Map.of(), false);

    private final Map<Class<?>, Codec<?>> custom;
    private final boolean strict;

    private TypeCodecs(Map<Class<?>, Codec<?>> custom, boolean strict) {
        this.custom = custom;
        this.strict = strict;
    }

    /** {@return codecs for the built-in types, which ignore unknown keys in records} */
    public static TypeCodecs standard() {
        return STANDARD;
    }

    /** {@return a builder for further types or strict records} */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * {@return the codec of a type}
     *
     * @param type the type, with its type arguments
     * @param <T> the type
     * @throws IllegalArgumentException when the type or a part of it is not supported
     */
    @SuppressWarnings("unchecked")
    public <T> Codec<T> codec(ValueType<T> type) {
        Objects.requireNonNull(type, "type");
        return (Codec<T>) resolve(type.type());
    }

    /**
     * {@return the codec of a class}
     *
     * @param type a class without type arguments, primitives are boxed
     * @param <T> the type
     * @throws IllegalArgumentException when the type or a part of it is not supported
     */
    public <T> Codec<T> codec(Class<T> type) {
        return codec(ValueType.of(type));
    }

    /**
     * {@return the codec of a record}
     *
     * @param type a record class
     * @param <T> the record type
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

        /** {@return this builder, whose codecs then reject unknown keys in records} */
        public Builder strict() {
            this.strict = true;
            return this;
        }

        /** {@return the codecs} */
        public TypeCodecs build() {
            return new TypeCodecs(Map.copyOf(codecs), strict);
        }
    }
}
