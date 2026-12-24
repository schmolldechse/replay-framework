package dev.voldechse.replayframework.api.document.codec;

import dev.voldechse.replayframework.api.document.Codec;
import dev.voldechse.replayframework.api.document.DocumentException;
import dev.voldechse.replayframework.api.document.Field;
import dev.voldechse.replayframework.api.document.Shape;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.node.Node;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

/**
 * A codec of a class that is not a record, built from {@link Field}s.
 *
 * <pre>{@code
 * static final Field<String> NAME = Codecs.STRING.field("name");
 * static final Field<Integer> SIZE = Codecs.INT.field("size").withDefault(16);
 *
 * static final Codec<Arena> CODEC = ObjectCodec.builder("Arena")
 *         .field(NAME, Arena::name)
 *         .field(SIZE, Arena::size)
 *         .build(document -> new Arena(document.require(NAME), document.require(SIZE)));
 * }</pre>
 *
 * <p>Fields are written in the order they were added. A {@code null} getter
 * result leaves the key out. Unknown keys are ignored unless
 * {@link Builder#strict()} is set. A runtime exception from the decoding
 * function becomes {@link DocumentException.Kind#INVALID}.</p>
 *
 * @param <T> the type
 */
public final class ObjectCodec<T> implements Codec<T> {

    private final String description;
    private final List<Binding<T, ?>> bindings;
    private final Function<Document, ? extends T> decoder;
    private final Set<String> knownKeys;
    private final boolean strict;

    private ObjectCodec(String description, List<Binding<T, ?>> bindings,
                        Function<Document, ? extends T> decoder, boolean strict) {
        this.description = description;
        this.bindings = List.copyOf(bindings);
        this.decoder = decoder;
        this.strict = strict;
        Set<String> keys = new LinkedHashSet<>();
        for (Binding<T, ?> binding : bindings) {
            keys.add(binding.field.name());
            keys.addAll(binding.field.aliases());
        }
        this.knownKeys = Set.copyOf(keys);
    }

    /**
     * {@return a builder}
     *
     * @param description the type's name, for error messages
     * @param <T> the type
     */
    public static <T> Builder<T> builder(String description) {
        return new Builder<>(description);
    }

    /** {@return the fields in write order} */
    public List<Field<?>> fields() {
        List<Field<?>> fields = new ArrayList<>(bindings.size());
        for (Binding<T, ?> binding : bindings) {
            fields.add(binding.field);
        }
        return List.copyOf(fields);
    }

    @Override
    public Node encode(T value) {
        Document.Builder document = Document.builder();
        for (Binding<T, ?> binding : bindings) {
            binding.write(value, document);
        }
        return document.build();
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
        T value;
        try {
            value = decoder.apply(document);
        } catch (DocumentException failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw DocumentException.invalid(
                    failure.getMessage() == null ? failure.toString() : failure.getMessage(), failure);
        }
        if (value == null) {
            throw DocumentException.invalid("decoded to null");
        }
        return value;
    }

    @Override
    public String describe() {
        return description;
    }

    @Override
    public Shape shape() {
        return new Shape.Structure(this, description, () -> bindings.stream()
                .map(binding -> new Shape.Property(
                        binding.field.name(), !binding.field.hasDefault(), binding.field.codec().shape()))
                .toList());
    }

    private record Binding<T, V>(Field<V> field, Function<? super T, ? extends V> getter) {
        void write(T value, Document.Builder document) {
            V part = getter.apply(value);
            if (part != null) {
                document.put(field, part);
            }
        }
    }

    /**
     * Configures an {@link ObjectCodec}. Not thread-safe.
     *
     * @param <T> the type
     */
    public static final class Builder<T> {

        private final String description;
        private final List<Binding<T, ?>> bindings = new ArrayList<>();
        private final Set<String> names = new LinkedHashSet<>();
        private boolean strict;

        private Builder(String description) {
            this.description = Objects.requireNonNull(description, "description");
        }

        /**
         * {@return this builder}
         *
         * @param field the field
         * @param getter reads the field's value from the object, {@code null} leaves the key out
         * @param <V> the field's type
         */
        public <V> Builder<T> field(Field<V> field, Function<? super T, ? extends V> getter) {
            Objects.requireNonNull(field, "field");
            Objects.requireNonNull(getter, "getter");
            if (!names.add(field.name())) {
                throw new IllegalArgumentException("Duplicate field " + field.name());
            }
            bindings.add(new Binding<>(field, getter));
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
         * @param decoder creates the object from the document, usually with
         *     {@link Document#require(Field)}
         */
        public ObjectCodec<T> build(Function<Document, ? extends T> decoder) {
            return new ObjectCodec<>(description, bindings, Objects.requireNonNull(decoder, "decoder"), strict);
        }
    }
}
