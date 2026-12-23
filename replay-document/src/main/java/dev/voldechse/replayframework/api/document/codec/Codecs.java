package dev.voldechse.replayframework.api.document.codec;

import dev.voldechse.replayframework.api.document.Codec;
import dev.voldechse.replayframework.api.document.DocumentException;
import dev.voldechse.replayframework.api.document.Shape;
import dev.voldechse.replayframework.api.document.node.ArrayNode;
import dev.voldechse.replayframework.api.document.node.BooleanNode;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.node.Node;
import dev.voldechse.replayframework.api.document.node.NumberNode;
import dev.voldechse.replayframework.api.document.node.StringNode;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

/**
 * Codecs of common types.
 *
 * <p>Numbers are exact: {@link #INT} rejects {@code 1.5} and {@code 3000000000}
 * instead of rounding. Text formats follow ISO where there is one:
 * {@link #INSTANT} as {@code 2026-12-07T10:15:30Z}, {@link #DURATION} as
 * {@code PT15S}.</p>
 */
public final class Codecs {

    /** Guards {@link #BIG_INTEGER} against numbers like {@code 1e999999999}. */
    private static final int MAX_INTEGER_DIGITS = 4096;

    private Codecs() {
    }

    /** Any node, unchanged. */
    public static final Codec<Node> NODE = Codec.of("value", node -> node, node -> node);

    /** An object. */
    public static final Codec<Document> DOCUMENT = Codec.of("object", document -> document, node -> {
        if (node instanceof Document document) {
            return document;
        }
        throw DocumentException.wrongType("object", node);
    });

    /** An array of any nodes. */
    public static final Codec<ArrayNode> ARRAY = Codec.of("array", array -> array, node -> {
        if (node instanceof ArrayNode array) {
            return array;
        }
        throw DocumentException.wrongType("array", node);
    });

    /** A string. */
    public static final Codec<String> STRING = Codec.<String>of("string", StringNode::of, Codecs::string)
            .shaped(() -> Shape.text(Shape.Format.PLAIN));

    /** A boolean. */
    public static final Codec<Boolean> BOOLEAN = Codec.<Boolean>of("boolean", BooleanNode::of, node -> {
        if (node instanceof BooleanNode bool) {
            return bool.value();
        }
        throw DocumentException.wrongType("boolean", node);
    }).shaped(Shape.Bool::new);

    /** Any number, exactly. */
    public static final Codec<BigDecimal> BIG_DECIMAL = Codec.<BigDecimal>of("number", NumberNode::of, Codecs::number)
            .shaped(() -> new Shape.Numeric(false));

    /** A whole number of any size. */
    public static final Codec<BigInteger> BIG_INTEGER = Codec.<BigInteger>of("integer", NumberNode::of,
            node -> exact(node, "integer", value -> {
                if (value.precision() - value.scale() > MAX_INTEGER_DIGITS) {
                    throw new ArithmeticException("too many digits");
                }
                return value.toBigIntegerExact();
            }))
            .shaped(() -> new Shape.Numeric(true));

    /** A whole number in the range of {@code long}. */
    public static final Codec<Long> LONG = Codec.<Long>of("integer", NumberNode::of,
            node -> exact(node, "integer", BigDecimal::longValueExact))
            .shaped(() -> new Shape.Numeric(true));

    /** A whole number in the range of {@code int}. */
    public static final Codec<Integer> INT = Codec.<Integer>of("integer", value -> NumberNode.of(value),
            node -> exact(node, "integer", BigDecimal::intValueExact))
            .shaped(() -> new Shape.Numeric(true));

    /** A whole number in the range of {@code short}. */
    public static final Codec<Short> SHORT = Codec.<Short>of("integer", value -> NumberNode.of(value),
            node -> exact(node, "integer", BigDecimal::shortValueExact))
            .shaped(() -> new Shape.Numeric(true));

    /** A whole number in the range of {@code byte}. */
    public static final Codec<Byte> BYTE = Codec.<Byte>of("integer", value -> NumberNode.of(value),
            node -> exact(node, "integer", BigDecimal::byteValueExact))
            .shaped(() -> new Shape.Numeric(true));

    /** A finite number, rounded to the nearest double. */
    public static final Codec<Double> DOUBLE = Codec.<Double>of("number", value -> NumberNode.of(value), node -> {
        double value = number(node).doubleValue();
        if (Double.isInfinite(value)) {
            throw DocumentException.invalid("number " + node + " is out of range");
        }
        return value;
    })
            .shaped(() -> new Shape.Numeric(false));

    /** A finite number, rounded to the nearest float; written as {@link Float#toString(float)} shows it. */
    public static final Codec<Float> FLOAT = Codec.<Float>of("number", value -> {
        if (!Float.isFinite(value)) {
            throw new IllegalArgumentException("A document number must be finite: " + value);
        }
        return NumberNode.of(new BigDecimal(Float.toString(value)));
    }, node -> {
        float value = number(node).floatValue();
        if (Float.isInfinite(value)) {
            throw DocumentException.invalid("number " + node + " is out of range");
        }
        return value;
    })
            .shaped(() -> new Shape.Numeric(false));

    /** A UUID as text, such as {@code 123e4567-e89b-12d3-a456-426614174000}. */
    public static final Codec<UUID> UUID_CODEC = text("UUID", UUID::toString, UUID::fromString)
            .shaped(() -> Shape.text(Shape.Format.UUID));

    /** A point in time in ISO-8601, such as {@code 2026-12-07T10:15:30Z}. */
    public static final Codec<Instant> INSTANT = text("ISO-8601 instant", Instant::toString, Instant::parse)
            .shaped(() -> Shape.text(Shape.Format.INSTANT));

    /** A duration in ISO-8601, such as {@code PT15S}. */
    public static final Codec<Duration> DURATION = text("ISO-8601 duration", Duration::toString, Duration::parse)
            .shaped(() -> Shape.text(Shape.Format.DURATION));

    /** A URI. */
    public static final Codec<URI> URI_CODEC = Codecs.<URI>text("URI", URI::toString, text -> {
        try {
            return new URI(text);
        } catch (URISyntaxException invalid) {
            throw new IllegalArgumentException(invalid.getMessage(), invalid);
        }
    }).shaped(() -> Shape.text(Shape.Format.URI));

    /** Bytes as standard Base64. */
    public static final Codec<byte[]> BYTES = Codecs.<byte[]>text("Base64",
            bytes -> Base64.getEncoder().encodeToString(bytes),
            text -> Base64.getDecoder().decode(text))
            .shaped(() -> Shape.text(Shape.Format.BASE64));

    /**
     * A namespaced key such as {@code minecraft:overworld} (Adventure's
     * {@code Key}). Created on first use, so the kit also runs where
     * Adventure is not on the classpath.
     *
     * @return the codec of Adventure keys
     */
    public static Codec<net.kyori.adventure.key.Key> key() {
        return AdventureCodecs.KEY;
    }

    /**
     * An enum constant by its name. Reading ignores case; writing uses the
     * constant's name.
     *
     * @param type the enum class
     * @param <E> the enum type
     * @return the codec
     */
    public static <E extends Enum<E>> Codec<E> enumOf(Class<E> type) {
        Objects.requireNonNull(type, "type");
        Map<String, E> byName = new LinkedHashMap<>();
        for (E constant : type.getEnumConstants()) {
            byName.put(constant.name().toLowerCase(Locale.ROOT), constant);
        }
        String expected = "one of " + Arrays.stream(type.getEnumConstants()).map(Enum::name).toList();
        List<String> names = Arrays.stream(type.getEnumConstants()).map(Enum::name).toList();
        return Codec.<E>of(type.getSimpleName(), constant -> StringNode.of(constant.name()), node -> {
            E constant = byName.get(string(node).toLowerCase(Locale.ROOT));
            if (constant == null) {
                throw DocumentException.invalid("expected " + expected + ", got \"" + string(node) + "\"");
            }
            return constant;
        }).shaped(() -> new Shape.Choice(names));
    }

    /**
     * A value written as text.
     *
     * @param description what the text holds, for error messages
     * @param write value to text
     * @param read text to value; a runtime exception becomes {@link DocumentException.Kind#INVALID}
     * @param <T> the type
     * @return the codec
     */
    public static <T> Codec<T> text(String description, Function<? super T, String> write,
                                    Function<String, ? extends T> read) {
        return Codec.<T>of(description, value -> StringNode.of(write.apply(value)), node -> {
            String text = string(node);
            try {
                return read.apply(text);
            } catch (DocumentException failure) {
                throw failure;
            } catch (RuntimeException failure) {
                throw DocumentException.invalid(
                        "expected " + description + ", got \"" + abbreviate(text) + "\"", failure);
            }
        }).shaped(() -> Shape.text(Shape.Format.PLAIN));
    }

    /**
     * {@return the codec of an unmodifiable list, same as {@link Codec#listOf()}}
     *
     * @param element the codec of each element
     * @param <T> the element type
     */
    public static <T> Codec<List<T>> listOf(Codec<T> element) {
        return element.listOf();
    }

    /**
     * {@return the codec of an unmodifiable set in array order, same as {@link Codec#setOf()}}
     *
     * @param element the codec of each element
     * @param <T> the element type
     */
    public static <T> Codec<Set<T>> setOf(Codec<T> element) {
        return element.setOf();
    }

    /**
     * {@return the codec of an object as an unmodifiable map, same as {@link Codec#mapOf()}}
     *
     * @param value the codec of each value
     * @param <T> the value type
     */
    public static <T> Codec<Map<String, T>> mapOf(Codec<T> value) {
        return value.mapOf();
    }

    /**
     * An object whose keys stand for values of another type, such as UUIDs.
     *
     * @param writeKey key to text
     * @param readKey text to key; a runtime exception becomes {@link DocumentException.Kind#INVALID}
     * @param value the codec of each value
     * @param <K> the key type
     * @param <T> the value type
     * @return the codec of an unmodifiable map in key order
     */
    public static <K, T> Codec<Map<K, T>> mapOf(Function<? super K, String> writeKey,
                                                Function<String, ? extends K> readKey, Codec<T> value) {
        return value.mapOf(writeKey, readKey);
    }

    static String string(Node node) {
        if (node instanceof StringNode string) {
            return string.value();
        }
        throw DocumentException.wrongType("string", node);
    }

    static BigDecimal number(Node node) {
        if (node instanceof NumberNode number) {
            return number.value();
        }
        throw DocumentException.wrongType("number", node);
    }

    private static <T> T exact(Node node, String expected, Function<BigDecimal, T> conversion) {
        if (!(node instanceof NumberNode number)) {
            throw DocumentException.wrongType(expected, node);
        }
        try {
            return conversion.apply(number.value());
        } catch (ArithmeticException outOfRange) {
            throw DocumentException.invalid(number.isWhole()
                    ? "number " + number + " is out of range"
                    : "expected " + expected + ", got " + number);
        }
    }

    private static String abbreviate(String text) {
        return text.length() <= 64 ? text : text.substring(0, 61) + "...";
    }

    /** Keeps Adventure out of {@link Codecs}' class initialization. */
    private static final class AdventureCodecs {
        static final Codec<net.kyori.adventure.key.Key> KEY = Codecs.<net.kyori.adventure.key.Key>text("namespaced key",
                net.kyori.adventure.key.Key::asString, net.kyori.adventure.key.Key::key)
                .shaped(() -> Shape.text(Shape.Format.KEY));
    }
}
