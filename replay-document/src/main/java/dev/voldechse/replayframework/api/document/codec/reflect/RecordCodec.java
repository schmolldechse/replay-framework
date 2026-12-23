package dev.voldechse.replayframework.api.document.codec.reflect;

import dev.voldechse.replayframework.api.document.Codec;
import dev.voldechse.replayframework.api.document.DocumentException;
import dev.voldechse.replayframework.api.document.Field;
import dev.voldechse.replayframework.api.document.Shape;
import dev.voldechse.replayframework.api.document.codec.Codecs;
import dev.voldechse.replayframework.api.document.node.ArrayNode;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.node.Node;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Maps a record to an object through its components, in declaration order.
 *
 * <pre>{@code
 * record Storage(String bucket, int port, Optional<Duration> timeout, List<String> tags) {}
 *
 * Codec<Storage> codec = RecordCodec.of(Storage.class);
 * }</pre>
 *
 * <h2>Component types</h2>
 * <p>Strings, primitives and their boxes, {@link BigDecimal}, {@link BigInteger},
 * {@link UUID}, {@link Instant}, {@link Duration}, {@link URI}, {@code byte[]},
 * enums, Adventure keys, {@link Document}, {@link ArrayNode}, {@link Node},
 * nested records, and {@link Optional}, {@link List}, {@link Set} and
 * {@link Map} of these. Map keys are strings, UUIDs or enums. Other types
 * need a codec through {@link Builder#codec(Class, Codec)}; an unsupported
 * type fails when the codec is created, not when it is used.</p>
 *
 * <h2>Absent values</h2>
 * <p>An absent or null key reads as an empty {@code Optional}, list, set or
 * map, and a component annotated {@link DocumentNullable} reads as
 * {@code null}; every other component is required. Writing leaves out empty
 * {@code Optional}s and {@code null} components. A component annotated with
 * {@link DocumentName} uses that key; {@link DocumentIgnore} leaves it out.</p>
 *
 * <h2>Unknown keys</h2>
 * <p>Ignored by default, so newer files still load. {@link #strict()} rejects
 * them with {@link DocumentException.Kind#UNKNOWN_FIELD}.</p>
 *
 * <p>An exception from the record's constructor, such as a failed check in a
 * compact constructor, becomes {@link DocumentException.Kind#INVALID}.</p>
 *
 * @param <T> the record type
 */
public final class RecordCodec<T extends Record> implements Codec<T> {

    private final Class<T> type;
    private final Constructor<T> constructor;
    private final List<Component> components;
    private final Set<String> knownKeys;
    private final boolean strict;

    RecordCodec(Class<T> type, Constructor<T> constructor, List<Component> components, boolean strict) {
        this.type = type;
        this.constructor = constructor;
        this.components = components;
        this.strict = strict;
        Set<String> keys = new LinkedHashSet<>();
        for (Component component : components) {
            if (component.field != null) {
                keys.add(component.field.name());
                keys.addAll(component.field.aliases());
            }
        }
        this.knownKeys = Set.copyOf(keys);
    }

    /**
     * {@return a new tolerant codec with the built-in component types}
     *
     * @param type the record class
     * @param <T> the record type
     * @throws IllegalArgumentException when a component has an unsupported type
     */
    public static <T extends Record> RecordCodec<T> of(Class<T> type) {
        return TypeCodecs.standard().record(type);
    }

    /**
     * {@return a builder to add codecs of further types}
     *
     * @param type the record class
     * @param <T> the record type
     */
    public static <T extends Record> Builder<T> builder(Class<T> type) {
        return new Builder<>(type);
    }

    /** {@return a copy that rejects keys no component reads} */
    public RecordCodec<T> strict() {
        return strict ? this : new RecordCodec<>(type, constructor, components, true);
    }

    /** {@return the record class} */
    public Class<T> type() {
        return type;
    }

    /** {@return the fields of the components that are read and written, in order} */
    public List<Field<?>> fields() {
        List<Field<?>> fields = new ArrayList<>();
        for (Component component : components) {
            if (component.field != null) {
                fields.add(component.field);
            }
        }
        return List.copyOf(fields);
    }

    @Override
    public Node encode(T value) {
        if (!type.isInstance(value)) {
            throw DocumentException.invalid("expected " + type.getSimpleName() + ", got " + value.getClass().getName());
        }
        Document.Builder document = Document.builder();
        for (Component component : components) {
            if (component.field == null) {
                continue;
            }
            Object part = component.read(value);
            if (part == null || (part instanceof Optional<?> optional && optional.isEmpty())) {
                continue;
            }
            put(document, component.field, part);
        }
        return document.build();
    }

    @SuppressWarnings("unchecked")
    private static <V> void put(Document.Builder document, Field<V> field, Object value) {
        document.put(field, (V) value);
    }

    @Override
    public T decode(Node node) {
        Document document = Codecs.DOCUMENT.decode(node);
        if (strict) {
            for (String key : document.keys()) {
                if (!knownKeys.contains(key)) {
                    throw DocumentException.unknownField(key);
                }
            }
        }
        Object[] arguments = new Object[components.size()];
        for (int index = 0; index < arguments.length; index++) {
            Component component = components.get(index);
            if (component.field == null) {
                arguments[index] = component.ignoredValue;
            } else if (component.nullable) {
                arguments[index] = component.field.readFrom(document).orElse(null);
            } else {
                arguments[index] = component.field.requireFrom(document);
            }
        }
        try {
            return constructor.newInstance(arguments);
        } catch (InvocationTargetException failure) {
            Throwable cause = failure.getCause();
            if (cause instanceof DocumentException documentFailure) {
                throw documentFailure;
            }
            throw DocumentException.invalid(
                    cause.getMessage() == null ? cause.toString() : cause.getMessage(), cause);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cannot create " + type.getName(), failure);
        }
    }

    @Override
    public String describe() {
        return type.getSimpleName();
    }

    @Override
    public Shape shape() {
        return new Shape.Structure(this, type.getSimpleName(), () -> components.stream()
                .filter(component -> component.field != null)
                .map(component -> new Shape.Property(
                        component.field.name(),
                        !component.nullable && !component.field.hasDefault(),
                        component.field.codec().shape()))
                .toList());
    }

    @Override
    public String toString() {
        return "RecordCodec[" + type.getName() + (strict ? ", strict" : "") + "]";
    }

    /** One record component: how to read it from the record and from a document. */
    static final class Component {
        private final Method accessor;
        private final Field<?> field;
        private final Object ignoredValue;
        private final boolean nullable;

        Component(Method accessor, Field<?> field, Object ignoredValue, boolean nullable) {
            this.accessor = accessor;
            this.field = field;
            this.ignoredValue = ignoredValue;
            this.nullable = nullable;
        }

        private Object read(Record record) {
            try {
                return accessor.invoke(record);
            } catch (InvocationTargetException failure) {
                throw new IllegalStateException("Accessor " + accessor.getName() + " failed", failure.getCause());
            } catch (IllegalAccessException failure) {
                throw new IllegalStateException("Cannot read " + accessor.getName(), failure);
            }
        }
    }

    /**
     * Configures a {@link RecordCodec}.
     *
     * @param <T> the record type
     */
    public static final class Builder<T extends Record> {

        private final Class<T> type;
        private final Map<Class<?>, Codec<?>> codecs = new LinkedHashMap<>();
        private boolean strict;

        private Builder(Class<T> type) {
            this.type = Objects.requireNonNull(type, "type");
            if (!type.isRecord()) {
                throw new IllegalArgumentException(type.getName() + " is not a record");
            }
        }

        /**
         * Uses a codec for every component of a type, also inside lists,
         * optionals and nested records. Takes precedence over the built-in
         * codecs.
         *
         * @param valueType the component type
         * @param codec its codec
         * @param <V> the type
         * @return this builder
         */
        public <V> Builder<T> codec(Class<V> valueType, Codec<V> codec) {
            codecs.put(Objects.requireNonNull(valueType, "valueType"), Objects.requireNonNull(codec, "codec"));
            return this;
        }

        /** {@return this builder, building a codec that rejects unknown keys} */
        public Builder<T> strict() {
            this.strict = true;
            return this;
        }

        /**
         * {@return the codec}
         *
         * @throws IllegalArgumentException when a component has an unsupported type
         */
        public RecordCodec<T> build() {
            return new TypeResolver(Map.copyOf(codecs), strict).record(type);
        }
    }
}
