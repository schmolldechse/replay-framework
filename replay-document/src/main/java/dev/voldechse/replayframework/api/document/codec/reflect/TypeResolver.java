package dev.voldechse.replayframework.api.document.codec.reflect;

import dev.voldechse.replayframework.api.document.Codec;
import dev.voldechse.replayframework.api.document.Field;
import dev.voldechse.replayframework.api.document.Shape;
import dev.voldechse.replayframework.api.document.codec.Codecs;
import dev.voldechse.replayframework.api.document.node.ArrayNode;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.node.Node;
import dev.voldechse.replayframework.api.document.node.StringNode;
import java.lang.reflect.Constructor;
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
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Resolves Java types to codecs for {@link TypeCodecs} and {@link RecordCodec}.
 * One resolver serves one resolution, so records that contain themselves
 * terminate. Not thread-safe; never shared.
 */
final class TypeResolver {

    private final Map<Class<?>, Codec<?>> custom;
    private final boolean strict;
    private final Map<Class<?>, Codec<?>> records = new HashMap<>();

    TypeResolver(Map<Class<?>, Codec<?>> custom, boolean strict) {
        this.custom = custom;
        this.strict = strict;
    }

    <R extends Record> RecordCodec<R> record(Class<R> type) {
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

        List<RecordCodec.Component> components = new ArrayList<>(declared.length);
        for (RecordComponent component : declared) {
            Method accessor = component.getAccessor();
            if (!accessor.trySetAccessible()) {
                throw new IllegalArgumentException("Cannot access " + type.getName() + "." + component.getName());
            }
            if (component.isAnnotationPresent(DocumentIgnore.class)) {
                components.add(new RecordCodec.Component(accessor, null, ignoredValue(component.getType()), false));
                continue;
            }
            Codec<?> codec;
            try {
                codec = codec(component.getGenericType());
            } catch (IllegalArgumentException unsupported) {
                throw new IllegalArgumentException(type.getName() + "." + component.getName() + ": "
                        + unsupported.getMessage(), unsupported);
            }
            boolean nullable = component.isAnnotationPresent(DocumentNullable.class);
            if (nullable && component.getType().isPrimitive()) {
                throw new IllegalArgumentException(type.getName() + "." + component.getName()
                        + ": a primitive cannot be @DocumentNullable");
            }
            components.add(new RecordCodec.Component(accessor, field(component, codec), null, nullable));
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

    Codec<?> codec(Type type) {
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
            return Codecs.mapOf(UUID::toString, UUID::fromString, value)
                    .shaped(() -> new Shape.Dictionary(Shape.text(Shape.Format.UUID), value.shape()));
        }
        if (keyType instanceof Class<?> keyClass && keyClass.isEnum()) {
            Codec<?> enumCodec = Codecs.enumOf((Class) keyClass);
            return Codecs.mapOf(key -> ((Enum<?>) key).name(),
                    name -> enumCodec.decode(StringNode.of(name)), value)
                    .shaped(() -> new Shape.Dictionary(enumCodec.shape(), value.shape()));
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

        @Override
        public Shape shape() {
            return target.shape();
        }
    }
}
