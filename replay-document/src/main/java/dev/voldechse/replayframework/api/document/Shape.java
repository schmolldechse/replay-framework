package dev.voldechse.replayframework.api.document;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * What the nodes of a {@link Codec} look like, for tools that build an input
 * for a value without knowing its Java type, such as an editor.
 *
 * <p>A shape guides; it does not validate. The codec stays the judge of a
 * value, so checks added with {@link Codec#validate} are not part of it. A
 * codec that cannot tell says {@link Any}.</p>
 *
 * <p>The properties of a {@link Structure} are read only when asked for, so a
 * type that contains itself has a finite shape. Two structures or unions with
 * the same {@code identity} describe the same type: whoever walks a shape
 * stops there when it has seen the identity before.</p>
 */
public sealed interface Shape {

    /** {@return a shape that says nothing} */
    static Shape any() {
        return new Any();
    }

    /**
     * {@return the shape of a string with a format}
     *
     * @param format what the string holds
     */
    static Shape text(Format format) {
        return new Text(format);
    }

    /** What a string holds. */
    enum Format {
        /** Any text. */
        PLAIN,
        /** A UUID. */
        UUID,
        /** An ISO-8601 instant. */
        INSTANT,
        /** An ISO-8601 duration. */
        DURATION,
        /** A URI. */
        URI,
        /** Bytes as Base64. */
        BASE64,
        /** A namespaced key. */
        KEY
    }

    /** Any node. */
    record Any() implements Shape {
    }

    /**
     * A string.
     *
     * @param format what it holds
     */
    record Text(Format format) implements Shape {
        /** Validates that a format is present. */
        public Text {
            Objects.requireNonNull(format, "format");
        }
    }

    /**
     * A number.
     *
     * @param whole whether it has no fraction
     */
    record Numeric(boolean whole) implements Shape {
    }

    /** A boolean. */
    record Bool() implements Shape {
    }

    /**
     * One of a few strings, such as the names of an enumeration.
     *
     * @param values the strings, in order
     */
    record Choice(List<String> values) implements Shape {
        /** Copies the strings. */
        public Choice {
            values = List.copyOf(values);
        }
    }

    /**
     * An array.
     *
     * @param element every element
     * @param unique whether an element may occur only once
     */
    record Sequence(Shape element, boolean unique) implements Shape {
        /** Validates that the shape of the elements is present. */
        public Sequence {
            Objects.requireNonNull(element, "element");
        }
    }

    /**
     * An object whose keys are data.
     *
     * @param key every key
     * @param value every value
     */
    record Dictionary(Shape key, Shape value) implements Shape {
        /** Validates that both shapes are present. */
        public Dictionary {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(value, "value");
        }
    }

    /**
     * An object with named properties.
     *
     * @param identity equal for shapes of the same type
     * @param name a short name of the type
     * @param properties the properties in order, read on demand
     */
    record Structure(Object identity, String name, Supplier<List<Property>> properties) implements Shape {
        /** Validates that every part is present. */
        public Structure {
            Objects.requireNonNull(identity, "identity");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(properties, "properties");
        }
    }

    /**
     * One of several objects, told apart by a property.
     *
     * @param identity equal for shapes of the same type
     * @param name a short name of the type
     * @param discriminator the property that names the variant
     * @param variants the shape of each variant, without the discriminator
     */
    record Union(Object identity, String name, String discriminator, Map<String, Shape> variants) implements Shape {
        /** Validates the parts and copies the variants. */
        public Union {
            Objects.requireNonNull(identity, "identity");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(discriminator, "discriminator");
            variants = Collections.unmodifiableMap(new LinkedHashMap<>(variants));
        }
    }

    /**
     * A property of a {@link Structure}.
     *
     * @param name its key
     * @param required whether an object without it is refused
     * @param shape its value
     */
    record Property(String name, boolean required, Shape shape) {
        /** Validates that every part is present. */
        public Property {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(shape, "shape");
        }
    }
}
