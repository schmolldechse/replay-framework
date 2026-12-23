package dev.voldechse.replayframework.api.document.codec;

import dev.voldechse.replayframework.api.document.Codec;
import dev.voldechse.replayframework.api.document.DocumentException;
import dev.voldechse.replayframework.api.document.Shape;
import dev.voldechse.replayframework.api.document.Field;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.node.Node;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * A codec of a type with several variants, such as a sealed interface. Each
 * variant is an object; a discriminator key names the variant.
 *
 * <pre>{@code
 * sealed interface Target permits Disk, S3 {}
 *
 * static final Codec<Target> CODEC = UnionCodec.builder(Target.class)
 *         .variant("disk", Disk.class, RecordCodec.of(Disk.class))
 *         .variant("s3", S3.class, RecordCodec.of(S3.class))
 *         .build();
 *
 * // {"type": "s3", "bucket": "replays"}
 * }</pre>
 *
 * <p>The discriminator is written first. It is removed before the variant's
 * codec decodes the object, so strict variant codecs do not reject it. A
 * variant's codec must encode to an object.</p>
 *
 * @param <T> the common type
 */
public final class UnionCodec<T> implements Codec<T> {

    /** The default discriminator key. */
    public static final String DEFAULT_DISCRIMINATOR = "type";

    private final Class<T> type;
    private final String discriminator;
    private final Map<String, Variant<? extends T>> byName;
    private final List<Variant<? extends T>> variants;

    private UnionCodec(Class<T> type, String discriminator, List<Variant<? extends T>> variants) {
        this.type = type;
        this.discriminator = discriminator;
        this.variants = List.copyOf(variants);
        Map<String, Variant<? extends T>> byName = new LinkedHashMap<>();
        for (Variant<? extends T> variant : variants) {
            byName.put(variant.name, variant);
        }
        this.byName = byName;
    }

    /**
     * {@return a builder}
     *
     * @param type the common type
     * @param <T> the common type
     */
    public static <T> Builder<T> builder(Class<T> type) {
        return new Builder<>(type);
    }

    /** {@return the discriminator key} */
    public String discriminator() {
        return discriminator;
    }

    /** {@return the variant names in the order they were added} */
    public List<String> variantNames() {
        return List.copyOf(byName.keySet());
    }

    @Override
    public Node encode(T value) {
        for (Variant<? extends T> variant : variants) {
            if (variant.type.isInstance(value)) {
                return variant.encode(value, discriminator);
            }
        }
        throw DocumentException.invalid("no variant of " + type.getSimpleName()
                + " for " + value.getClass().getName());
    }

    @Override
    public T decode(Node node) {
        Document document = Codecs.DOCUMENT.decode(node);
        String name = Field.of(discriminator, Codecs.STRING).requireFrom(document);
        Variant<? extends T> variant = byName.get(name);
        if (variant == null) {
            throw DocumentException.invalid("expected one of " + byName.keySet() + ", got \"" + name + "\"")
                    .within(discriminator);
        }
        return variant.codec.decode(document.without(discriminator));
    }

    @Override
    public String describe() {
        return type.getSimpleName();
    }

    @Override
    public Shape shape() {
        Map<String, Shape> shapes = new LinkedHashMap<>();
        for (Variant<? extends T> variant : variants) {
            shapes.put(variant.name, variant.codec.shape());
        }
        return new Shape.Union(this, type.getSimpleName(), discriminator, shapes);
    }

    private record Variant<V>(String name, Class<V> type, Codec<V> codec) {
        Node encode(Object value, String discriminator) {
            Node encoded = codec.encode(type.cast(value));
            if (!(encoded instanceof Document document)) {
                throw new IllegalStateException("The codec of variant " + name + " must encode an object, not "
                        + encoded.kind().label());
            }
            if (document.contains(discriminator)) {
                throw new IllegalStateException("Variant " + name + " already writes the key " + discriminator);
            }
            return Document.builder().put(discriminator, name).putAll(document).build();
        }
    }

    /**
     * Configures a {@link UnionCodec}. Not thread-safe.
     *
     * @param <T> the common type
     */
    public static final class Builder<T> {

        private final Class<T> type;
        private final List<Variant<? extends T>> variants = new ArrayList<>();
        private String discriminator = DEFAULT_DISCRIMINATOR;

        private Builder(Class<T> type) {
            this.type = Objects.requireNonNull(type, "type");
        }

        /**
         * {@return this builder}
         *
         * @param key the key that names the variant; {@value #DEFAULT_DISCRIMINATOR} by default
         */
        public Builder<T> discriminator(String key) {
            Objects.requireNonNull(key, "key");
            if (key.isEmpty()) {
                throw new IllegalArgumentException("The discriminator must not be empty");
            }
            this.discriminator = key;
            return this;
        }

        /**
         * Adds a variant. When encoding, the first variant whose class
         * matches the value wins, so add subclasses before their parents.
         *
         * @param name the discriminator value
         * @param variantType the variant's class
         * @param codec the variant's codec; must encode objects
         * @param <V> the variant type
         * @return this builder
         */
        public <V extends T> Builder<T> variant(String name, Class<V> variantType, Codec<V> codec) {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(variantType, "variantType");
            Objects.requireNonNull(codec, "codec");
            for (Variant<? extends T> existing : variants) {
                if (existing.name.equals(name)) {
                    throw new IllegalArgumentException("Duplicate variant " + name);
                }
            }
            variants.add(new Variant<>(name, variantType, codec));
            return this;
        }

        /** {@return the codec} */
        public UnionCodec<T> build() {
            if (variants.isEmpty()) {
                throw new IllegalStateException("A union needs at least one variant");
            }
            return new UnionCodec<>(type, discriminator, variants);
        }
    }
}
