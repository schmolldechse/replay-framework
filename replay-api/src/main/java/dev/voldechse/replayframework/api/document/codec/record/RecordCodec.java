package dev.voldechse.replayframework.api.document.codec.record;

import dev.voldechse.replayframework.api.document.ArrayNode;
import dev.voldechse.replayframework.api.document.Codec;
import dev.voldechse.replayframework.api.document.Document;
import dev.voldechse.replayframework.api.document.DocumentException;
import dev.voldechse.replayframework.api.document.Field;
import dev.voldechse.replayframework.api.document.Node;
import dev.voldechse.replayframework.api.document.StringNode;
import dev.voldechse.replayframework.api.document.codec.Codecs;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.lang.reflect.WildcardType;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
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
 * map; every other component is required. Writing leaves out empty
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

    private RecordCodec(Class<T> type, Constructor<T> constructor, List<Component> components, boolean strict) {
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
     * @param type the record class
     * @param <T> the record type
     * @return a tolerant codec with the built-in component types
     * @throws IllegalArgumentException when a component has an unsupported type
     */
    public static <T extends Record> RecordCodec<T> of(Class<T> type) {
        return builder(type).build();
    }

    /**
     * @param type the record class
     * @param <T> the record type
     * @return a builder to add codecs of further types
     */
    public static <T extends Record> Builder<T> builder(Class<T> type) {
        return new Builder<>(type);
    }

    /** @return a copy that rejects keys no component reads */
    public RecordCodec<T> strict() {
        return strict ? this : new RecordCodec<>(type, constructor, components, true);
    }

    /** @return the record class */
    public Class<T> type() {
        return type;
    }

    /** @return the fields of the components that are read and written, in order */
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
            arguments[index] = component.field == null
                    ? component.ignoredValue
                    : component.field.requireFrom(document);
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
    public String toString() {
        return "RecordCodec[" + type.getName() + (strict ? ", strict" : "") + "]";
    }

    /** One record component: how to read it from the record and from a document. */
    private static final class Component {
        private final Method accessor;
        private final Field<?> field;
        private final Object ignoredValue;

        private Component(Method accessor, Field<?> field, Object ignoredValue) {
            this.accessor = accessor;
            this.field = field;
            this.ignoredValue = ignoredValue;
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

        /** @return this builder, building a codec that rejects unknown keys */
        public Builder<T> strict() {
            this.strict = true;
            return this;
        }

        /**
         * @return the codec
         * @throws IllegalArgumentException when a component has an unsupported type
         */
        public RecordCodec<T> build() {
            return new Resolver(Map.copyOf(codecs), strict).record(type);
        }
    }

    /** Resolves component types to codecs; shared by nested records so recursion terminates. */
    private static final class Resolver {

        private final Map<Class<?>, Codec<?>> custom;
        private final boolean strict;
        private final Map<Class<?>, Codec<?>> records = new HashMap<>();

        private Resolver(Map<Class<?>, Codec<?>> custom, boolean strict) {
            this.custom = custom;
            this.strict = strict;
        }

        private <R extends Record> RecordCodec<R> record(Class<R> type) {
            RecordComponent[] declared = type.getRecordComponents();
            Class<?>[] parameterTypes = new Class<?>[declared.length];
            for (int index = 0; index < declared.length; index++) {
                parameterTypes[index] = declared[index].getType();
            }
            Constructor<R> constructor;
            try {
                constructor = type.getDeclaredConstructor(parameterTypes);
            } catch (NoSuchMethodException impossible) {
                throw new IllegalArgumentException("No canonical constructor in " + type.getName(), impossible);
            }
            if (!constructor.trySetAccessible()) {
                throw new IllegalArgumentException("Cannot access the constructor of " + type.getName()
                        + "; make the record public or open its package");
            }

            List<Component> components = new ArrayList<>(declared.length);
            for (RecordComponent component : declared) {
                Method accessor = component.getAccessor();
                if (!accessor.trySetAccessible()) {
                    throw new IllegalArgumentException("Cannot access " + type.getName() + "." + component.getName());
                }
                if (component.isAnnotationPresent(DocumentIgnore.class)) {
                    components.add(new Component(accessor, null, ignoredValue(component.getType())));
                    continue;
                }
                Codec<?> codec;
                try {
                    codec = codec(component.getGenericType());
                } catch (IllegalArgumentException unsupported) {
                    throw new IllegalArgumentException(type.getName() + "." + component.getName() + ": "
                            + unsupported.getMessage(), unsupported);
                }
                components.add(new Component(accessor, field(component, codec), null));
            }
            return new RecordCodec<>(type, constructor, List.copyOf(components), strict);
        }

        private static Field<?> field(RecordComponent component, Codec<?> codec) {
            DocumentName name = component.getAnnotation(DocumentName.class);
            Field<?> field = Field.of(name == null ? component.getName() : name.value(), codec);
            if (name != null && name.aliases().length > 0) {
                field = field.withAliases(name.aliases());
            }
            return withEmptyDefault(field, component.getType());
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        private static Field<?> withEmptyDefault(Field<?> field, Class<?> type) {
            Field raw = field;
            if (type == Optional.class) {
                return raw.withDefault(Optional.empty());
            }
            if (type == List.class) {
                return raw.withDefault(List.of());
            }
            if (type == Set.class) {
                return raw.withDefault(Set.of());
            }
            if (type == Map.class) {
                return raw.withDefault(Map.of());
            }
            return field;
        }

        private static Object ignoredValue(Class<?> type) {
            if (type == Optional.class) {
                return Optional.empty();
            }
            if (!type.isPrimitive()) {
                return null;
            }
            if (type == boolean.class) {
                return false;
            }
            if (type == char.class) {
                return '\0';
            }
            if (type == byte.class) {
                return (byte) 0;
            }
            if (type == short.class) {
                return (short) 0;
            }
            if (type == int.class) {
                return 0;
            }
            if (type == long.class) {
                return 0L;
            }
            if (type == float.class) {
                return 0F;
            }
            return 0D;
        }

        private Codec<?> codec(Type type) {
            if (type instanceof Class<?> raw) {
                return codec(raw);
            }
            if (type instanceof ParameterizedType parameterized && parameterized.getRawType() instanceof Class<?> raw) {
                Type[] arguments = parameterized.getActualTypeArguments();
                if (raw == Optional.class) {
                    return codec(arguments[0]).optional();
                }
                if (raw == List.class) {
                    return Codecs.listOf(codec(arguments[0]));
                }
                if (raw == Set.class) {
                    return Codecs.setOf(codec(arguments[0]));
                }
                if (raw == Map.class) {
                    return map(arguments[0], codec(arguments[1]));
                }
            }
            if (type instanceof WildcardType wildcard && wildcard.getUpperBounds().length == 1
                    && wildcard.getLowerBounds().length == 0) {
                return codec(wildcard.getUpperBounds()[0]);
            }
            throw new IllegalArgumentException("unsupported type " + type.getTypeName()
                    + "; register a codec with RecordCodec.builder(...).codec(type, codec)");
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        private Codec<?> map(Type keyType, Codec<?> value) {
            if (keyType == String.class) {
                return Codecs.mapOf(value);
            }
            if (keyType == UUID.class) {
                return Codecs.mapOf(UUID::toString, UUID::fromString, value);
            }
            if (keyType instanceof Class<?> keyClass && keyClass.isEnum()) {
                Codec<?> enumCodec = Codecs.enumOf((Class) keyClass);
                return Codecs.mapOf(key -> ((Enum<?>) key).name(),
                        name -> enumCodec.decode(StringNode.of(name)), value);
            }
            throw new IllegalArgumentException("unsupported map key type " + keyType.getTypeName()
                    + "; use String, UUID or an enum");
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        private Codec<?> codec(Class<?> type) {
            Codec<?> registered = custom.get(type);
            if (registered != null) {
                return registered;
            }
            Codec<?> builtIn = builtIn(type);
            if (builtIn != null) {
                return builtIn;
            }
            if (type.isEnum()) {
                return Codecs.enumOf((Class) type);
            }
            if (type.isRecord()) {
                Codec<?> known = records.get(type);
                if (known != null) {
                    return known;
                }
                LazyCodec<?> lazy = new LazyCodec<>(type.getSimpleName());
                records.put(type, lazy);
                RecordCodec<?> resolved = record((Class) type);
                lazy.target = (Codec) resolved;
                records.put(type, resolved);
                return resolved;
            }
            if (isAdventureKey(type)) {
                return Codecs.key();
            }
            throw new IllegalArgumentException("unsupported type " + type.getName()
                    + "; register a codec with RecordCodec.builder(...).codec(type, codec)");
        }

        private static Codec<?> builtIn(Class<?> type) {
            if (type == String.class) {
                return Codecs.STRING;
            }
            if (type == boolean.class || type == Boolean.class) {
                return Codecs.BOOLEAN;
            }
            if (type == int.class || type == Integer.class) {
                return Codecs.INT;
            }
            if (type == long.class || type == Long.class) {
                return Codecs.LONG;
            }
            if (type == double.class || type == Double.class) {
                return Codecs.DOUBLE;
            }
            if (type == float.class || type == Float.class) {
                return Codecs.FLOAT;
            }
            if (type == short.class || type == Short.class) {
                return Codecs.SHORT;
            }
            if (type == byte.class || type == Byte.class) {
                return Codecs.BYTE;
            }
            if (type == BigDecimal.class) {
                return Codecs.BIG_DECIMAL;
            }
            if (type == BigInteger.class) {
                return Codecs.BIG_INTEGER;
            }
            if (type == UUID.class) {
                return Codecs.UUID_CODEC;
            }
            if (type == Instant.class) {
                return Codecs.INSTANT;
            }
            if (type == Duration.class) {
                return Codecs.DURATION;
            }
            if (type == URI.class) {
                return Codecs.URI_CODEC;
            }
            if (type == byte[].class) {
                return Codecs.BYTES;
            }
            if (type == Document.class) {
                return Codecs.DOCUMENT;
            }
            if (type == ArrayNode.class) {
                return Codecs.ARRAY;
            }
            if (type == Node.class) {
                return Codecs.NODE;
            }
            return null;
        }

        private static boolean isAdventureKey(Class<?> type) {
            return type.getName().equals("net.kyori.adventure.key.Key");
        }
    }

    /** Stands in for a record codec while it is being built, for records that contain themselves. */
    private static final class LazyCodec<V> implements Codec<V> {
        private final String description;
        private Codec<V> target;

        private LazyCodec(String description) {
            this.description = description;
        }

        @Override
        public Node encode(V value) {
            return target.encode(value);
        }

        @Override
        public V decode(Node node) {
            return target.decode(node);
        }

        @Override
        public String describe() {
            return description;
        }
    }
}
