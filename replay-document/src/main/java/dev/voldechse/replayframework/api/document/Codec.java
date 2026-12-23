package dev.voldechse.replayframework.api.document;

import dev.voldechse.replayframework.api.document.node.Node;
import dev.voldechse.replayframework.api.document.node.NullNode;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Turns a value into a {@link Node} and back.
 *
 * <p>This interface and its combinators are the core. Ready-made codecs live
 * in sub-packages: {@code codec.Codecs} for common types,
 * {@code codec.ObjectCodec} and {@code codec.UnionCodec} to build codecs by
 * hand, {@code codec.reflect.RecordCodec} and {@code codec.reflect.TypeCodecs} for records and generic types. Codecs combine:
 * {@code Codecs.INT.validate(port -> port > 0, "must be positive").listOf()}.</p>
 *
 * <p>{@link #decode(Node)} throws {@link DocumentException} with the path
 * relative to the decoded node. Codecs are immutable and thread-safe.</p>
 *
 * @param <T> the type of the value
 */
public interface Codec<T> {

    /**
     * {@return the value as a node}
     *
     * @param value the value, never {@code null}
     */
    Node encode(T value);

    /**
     * {@return the value, never {@code null} unless the codec is {@link #nullable()}}
     *
     * @param node the node, never {@code null}
     * @throws DocumentException when the node does not fit
     */
    T decode(Node node);

    /** {@return a short name of the expected value, used in error messages} */
    default String describe() {
        return "value";
    }

    /** {@return what the nodes of this codec look like; {@link Shape#any()} when it cannot tell} */
    default Shape shape() {
        return Shape.any();
    }

    /**
     * Tells what the nodes of this codec look like, for a codec built with
     * {@link #of} or by hand. The codec itself is not changed by it.
     *
     * @param shape asked on every call of {@link #shape()}
     * @return the same codec with the shape
     */
    default Codec<T> shaped(Supplier<? extends Shape> shape) {
        Objects.requireNonNull(shape, "shape");
        Codec<T> upstream = this;
        return new Codec<>() {
            @Override
            public Node encode(T value) {
                return upstream.encode(value);
            }

            @Override
            public T decode(Node node) {
                return upstream.decode(node);
            }

            @Override
            public String describe() {
                return upstream.describe();
            }

            @Override
            public Shape shape() {
                return shape.get();
            }
        };
    }

    /**
     * Builds a codec from two functions.
     *
     * @param description what the codec expects, for error messages
     * @param encoder value to node
     * @param decoder node to value; may throw {@link DocumentException}
     * @param <T> the type
     * @return the codec
     */
    static <T> Codec<T> of(String description, Function<? super T, ? extends Node> encoder,
                           Function<? super Node, ? extends T> decoder) {
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(encoder, "encoder");
        Objects.requireNonNull(decoder, "decoder");
        return new Codec<>() {
            @Override
            public Node encode(T value) {
                return encoder.apply(value);
            }

            @Override
            public T decode(Node node) {
                return decoder.apply(node);
            }

            @Override
            public String describe() {
                return description;
            }
        };
    }

    /**
     * Converts the value on the way in and out, for example a string into a
     * domain type.
     *
     * @param read converts a decoded value; may throw any runtime exception,
     *        which becomes {@link DocumentException.Kind#INVALID}
     * @param write converts back before encoding
     * @param <V> the new type
     * @return the converting codec
     */
    default <V> Codec<V> xmap(Function<? super T, ? extends V> read, Function<? super V, ? extends T> write) {
        Objects.requireNonNull(read, "read");
        Objects.requireNonNull(write, "write");
        Codec<T> upstream = this;
        return new Codec<>() {
            @Override
            public Node encode(V value) {
                return upstream.encode(write.apply(value));
            }

            @Override
            public V decode(Node node) {
                T decoded = upstream.decode(node);
                try {
                    return read.apply(decoded);
                } catch (DocumentException failure) {
                    throw failure;
                } catch (RuntimeException failure) {
                    throw DocumentException.invalid(
                            failure.getMessage() == null ? failure.toString() : failure.getMessage(), failure);
                }
            }

            @Override
            public String describe() {
                return upstream.describe();
            }

            @Override
            public Shape shape() {
                return upstream.shape();
            }
        };
    }

    /**
     * Accepts only values that pass a check, on both decode and encode.
     *
     * @param check the condition
     * @param message why a value fails, such as {@code must not be negative}
     * @return the checking codec
     */
    default Codec<T> validate(Predicate<? super T> check, String message) {
        Objects.requireNonNull(check, "check");
        Objects.requireNonNull(message, "message");
        Codec<T> upstream = this;
        return new Codec<>() {
            @Override
            public Node encode(T value) {
                if (!check.test(value)) {
                    throw DocumentException.invalid(message);
                }
                return upstream.encode(value);
            }

            @Override
            public T decode(Node node) {
                T value = upstream.decode(node);
                if (!check.test(value)) {
                    throw DocumentException.invalid(message);
                }
                return value;
            }

            @Override
            public String describe() {
                return upstream.describe();
            }

            @Override
            public Shape shape() {
                return upstream.shape();
            }
        };
    }

    /**
     * Allows {@code null}: it is written as {@link NullNode} and read back as
     * {@code null}.
     *
     * @return the codec that accepts null
     */
    default Codec<T> nullable() {
        Codec<T> upstream = this;
        return new Codec<>() {
            @Override
            public Node encode(T value) {
                return value == null ? NullNode.INSTANCE : upstream.encode(value);
            }

            @Override
            public T decode(Node node) {
                return node.isNull() ? null : upstream.decode(node);
            }

            @Override
            public String describe() {
                return upstream.describe() + " or null";
            }

            @Override
            public Shape shape() {
                return upstream.shape();
            }
        };
    }

    /**
     * Reads {@link NullNode} as empty and writes empty as {@link NullNode}.
     *
     * @return the codec of an optional value
     */
    default Codec<Optional<T>> optional() {
        return nullable().xmap(Optional::ofNullable, value -> value.orElse(null));
    }

    /**
     * A failing element adds its index to the error's path.
     *
     * @return the codec of an unmodifiable list of such values
     */
    default Codec<List<T>> listOf() {
        return ContainerCodecs.list(this);
    }

    /**
     * Duplicates are rejected on reading.
     *
     * @return the codec of an unmodifiable set of such values, in array order
     */
    default Codec<Set<T>> setOf() {
        return ContainerCodecs.set(this);
    }

    /**
     * A failing value adds its key to the error's path.
     *
     * @return the codec of an object as an unmodifiable map of such values, in key order
     */
    default Codec<Map<String, T>> mapOf() {
        return ContainerCodecs.map(Function.identity(), Function.identity(), this);
    }

    /**
     * An object whose keys stand for values of another type, such as UUIDs.
     *
     * @param writeKey key to text
     * @param readKey text to key; a runtime exception becomes {@link DocumentException.Kind#INVALID}
     * @param <K> the key type
     * @return the codec of an unmodifiable map of such values, in key order
     */
    default <K> Codec<Map<K, T>> mapOf(Function<? super K, String> writeKey, Function<String, ? extends K> readKey) {
        return ContainerCodecs.map(writeKey, readKey, this);
    }

    /**
     * {@return a field of this codec under that key}
     *
     * @param name the key in a document
     */
    default Field<T> field(String name) {
        return Field.of(name, this);
    }
}
