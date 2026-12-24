package dev.voldechse.replayframework.api.document.type;

import java.lang.reflect.GenericArrayType;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.util.Map;
import java.util.Objects;

/**
 * A Java type including its type arguments, such as {@code List<Round>}.
 * A {@code Class} cannot hold type arguments. A value type can:
 *
 * <pre>{@code
 * ValueType<MatchSummary> summary = ValueType.of(MatchSummary.class);
 * ValueType<List<Round>> rounds = new ValueType<>() {};
 * ValueType<Map<UUID, List<Kill>>> kills = new ValueType<>() {};
 * }</pre>
 *
 * <p>The second form captures the type through an anonymous subclass, so the
 * type arguments survive erasure. Primitive classes are boxed:
 * {@code ValueType.of(int.class)} is {@code ValueType<Integer>}.</p>
 *
 * <p>Two value types are equal when they describe the same type. Immutable
 * and thread-safe.</p>
 *
 * @param <T> the type described
 */
public abstract class ValueType<T> {

    private static final Map<Class<?>, Class<?>> BOXES = Map.of(
            boolean.class, Boolean.class, byte.class, Byte.class, short.class, Short.class,
            char.class, Character.class, int.class, Integer.class, long.class, Long.class,
            float.class, Float.class, double.class, Double.class);

    private final Type type;
    private final Class<?> rawType;

    /**
     * Captures the type argument of an anonymous subclass:
     * {@code new ValueType<List<String>>() {}}.
     *
     * @throws IllegalStateException when the subclass does not give a concrete type argument
     */
    protected ValueType() {
        Type superclass = getClass().getGenericSuperclass();
        if (!(superclass instanceof ParameterizedType parameterized)
                || parameterized.getRawType() != ValueType.class) {
            throw new IllegalStateException("Create a value type as new ValueType<Concrete>() {}");
        }
        this.type = requireConcrete(parameterized.getActualTypeArguments()[0]);
        this.rawType = rawTypeOf(type);
    }

    private ValueType(Class<T> type) {
        this.type = type;
        this.rawType = type;
    }

    /**
     * {@return the value type of a class}
     *
     * @param type a class without type arguments, primitives are boxed
     * @param <T> the type
     */
    @SuppressWarnings("unchecked")
    public static <T> ValueType<T> of(Class<T> type) {
        Objects.requireNonNull(type, "type");
        Class<T> boxed = (Class<T>) BOXES.getOrDefault(type, type);
        return new ValueType<>(boxed) {
        };
    }

    /** {@return the full type, such as {@code java.util.List<Round>}} */
    public Type type() {
        return type;
    }

    /** {@return the class without type arguments, such as {@code List}} */
    public Class<?> rawType() {
        return rawType;
    }

    /**
     * Checks the class only: a {@code List<Integer>} passes for
     * {@code ValueType<List<String>>}. The codec checks the elements.
     *
     * @param value a value
     * @return whether the value is an instance of the raw type
     */
    public boolean isInstance(Object value) {
        return rawType.isInstance(value);
    }

    @Override
    public final boolean equals(Object other) {
        return other instanceof ValueType<?> valueType && type.equals(valueType.type);
    }

    @Override
    public final int hashCode() {
        return type.hashCode();
    }

    @Override
    public String toString() {
        return type.getTypeName();
    }

    private static Type requireConcrete(Type type) {
        if (type instanceof TypeVariable<?> variable) {
            throw new IllegalStateException("A value type needs a concrete type, not the variable " + variable);
        }
        if (type instanceof ParameterizedType parameterized) {
            for (Type argument : parameterized.getActualTypeArguments()) {
                requireConcrete(argument);
            }
        }
        if (type instanceof GenericArrayType array) {
            requireConcrete(array.getGenericComponentType());
        }
        return type;
    }

    private static Class<?> rawTypeOf(Type type) {
        if (type instanceof Class<?> raw) {
            return BOXES.getOrDefault(raw, raw);
        }
        if (type instanceof ParameterizedType parameterized && parameterized.getRawType() instanceof Class<?> raw) {
            return raw;
        }
        if (type instanceof GenericArrayType array) {
            return rawTypeOf(array.getGenericComponentType()).arrayType();
        }
        throw new IllegalStateException("Unsupported type " + type.getTypeName());
    }
}
