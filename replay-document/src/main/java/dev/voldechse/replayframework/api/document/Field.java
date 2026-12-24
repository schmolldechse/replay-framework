package dev.voldechse.replayframework.api.document;

import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.node.Node;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * A typed key of a {@link Document}: its name, its {@link Codec}, and
 * optionally a default and former names. Fields are meant to be constants:
 *
 * <pre>{@code
 * static final Field<Integer> PORT = Codecs.INT
 *         .validate(port -> port > 0 && port < 65536, "must be a port")
 *         .field("port")
 *         .withDefault(5432);
 *
 * int port = document.require(PORT);
 * }</pre>
 *
 * <p>Absent and {@code null} are the same for a field: both give the default,
 * or nothing. A value of the wrong type is never replaced by the default. It
 * fails with its path.</p>
 *
 * @param <T> the type of the value
 */
public final class Field<T> {

    private final String name;
    private final Codec<T> codec;
    private final List<String> aliases;
    private final Supplier<? extends T> defaultValue;

    private Field(String name, Codec<T> codec, List<String> aliases, Supplier<? extends T> defaultValue) {
        this.name = requireName(name);
        this.codec = Objects.requireNonNull(codec, "codec");
        this.aliases = List.copyOf(aliases);
        this.defaultValue = defaultValue;
    }

    /**
     * {@return the field, without default}
     *
     * @param name the key
     * @param codec the codec of the value
     * @param <T> the type
     */
    public static <T> Field<T> of(String name, Codec<T> codec) {
        return new Field<>(name, codec, List.of(), null);
    }

    /**
     * {@return a copy with that default}
     *
     * @param value the value used when the key is absent or null
     */
    public Field<T> withDefault(T value) {
        Objects.requireNonNull(value, "value");
        return new Field<>(name, codec, aliases, () -> value);
    }

    /**
     * {@return a copy with that default}
     *
     * @param value creates the value used when the key is absent or null,
     *     called on every read that needs it
     */
    public Field<T> withDefault(Supplier<? extends T> value) {
        Objects.requireNonNull(value, "value");
        return new Field<>(name, codec, aliases, value);
    }

    /**
     * Names this field had before. Reading falls back to them in order.
     * Writing always uses the current name.
     *
     * @param formerNames earlier keys
     * @return a copy that also reads the former names
     */
    public Field<T> withAliases(String... formerNames) {
        List<String> all = new ArrayList<>(aliases);
        for (String former : formerNames) {
            all.add(requireName(former));
        }
        return new Field<>(name, codec, all, defaultValue);
    }

    /**
     * {@return a copy whose codec checks the value}
     *
     * @param check the condition every value must meet
     * @param message why a value fails
     */
    public Field<T> validate(Predicate<? super T> check, String message) {
        return new Field<>(name, codec.validate(check, message), aliases, defaultValue);
    }

    /**
     * Converts the value on the way in and out. A default is converted too.
     *
     * @param read converts a decoded value
     * @param write converts back before encoding
     * @param <V> the new type
     * @return the converting field
     */
    public <V> Field<V> xmap(Function<? super T, ? extends V> read, Function<? super V, ? extends T> write) {
        Supplier<? extends T> upstream = defaultValue;
        return new Field<>(name, codec.xmap(read, write), aliases,
                upstream == null ? null : () -> read.apply(upstream.get()));
    }

    /** {@return the key} */
    public String name() {
        return name;
    }

    /** {@return the former keys, in the order they are tried} */
    public List<String> aliases() {
        return aliases;
    }

    /** {@return the codec} */
    public Codec<T> codec() {
        return codec;
    }

    /** {@return whether a default is set} */
    public boolean hasDefault() {
        return defaultValue != null;
    }

    /** {@return the default, if one is set} */
    public Optional<T> defaultValue() {
        return defaultValue == null ? Optional.empty() : Optional.of(defaultValue.get());
    }

    /**
     * {@return the node stored under the name or a former name, if any and not null}
     *
     * @param document the document
     */
    public Optional<Node> nodeIn(Document document) {
        Optional<Node> node = document.node(name).filter(found -> !found.isNull());
        for (int index = 0; node.isEmpty() && index < aliases.size(); index++) {
            node = document.node(aliases.get(index)).filter(found -> !found.isNull());
        }
        return node;
    }

    /**
     * {@return the value, the default, or empty}
     *
     * @param document the document
     * @throws DocumentException when the stored value does not fit
     */
    public Optional<T> readFrom(Document document) {
        Optional<Node> node = nodeIn(document);
        if (node.isPresent()) {
            return Optional.ofNullable(decodeAt(node.get(), keyOf(document)));
        }
        return defaultValue();
    }

    /**
     * {@return the value or the default}
     *
     * @param document the document
     * @throws DocumentException when the value is absent without default, or does not fit
     */
    public T requireFrom(Document document) {
        return readFrom(document).orElseThrow(() -> DocumentException.missing("required").within(name));
    }

    /**
     * {@return the value as a node}
     *
     * @param value the value
     * @throws DocumentException when the codec rejects it
     */
    public Node encode(T value) {
        try {
            return codec.encode(Objects.requireNonNull(value, "value"));
        } catch (DocumentException failure) {
            throw failure.within(name);
        }
    }

    private String keyOf(Document document) {
        if (document.contains(name) && !document.node(name).orElseThrow().isNull()) {
            return name;
        }
        for (String alias : aliases) {
            if (document.contains(alias)) {
                return alias;
            }
        }
        return name;
    }

    private T decodeAt(Node node, String key) {
        try {
            return codec.decode(node);
        } catch (DocumentException failure) {
            throw failure.within(key);
        }
    }

    private static String requireName(String name) {
        Objects.requireNonNull(name, "name");
        if (name.isEmpty()) {
            throw new IllegalArgumentException("A field name must not be empty");
        }
        return name;
    }

    @Override
    public String toString() {
        return "Field[" + name + (aliases.isEmpty() ? "" : ", formerly " + Arrays.toString(aliases.toArray())) + "]";
    }
}
