package dev.voldechse.replayframework.api.document.node;

import dev.voldechse.replayframework.api.document.Codec;
import dev.voldechse.replayframework.api.document.DocumentException;
import dev.voldechse.replayframework.api.document.Field;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * An object: keys in insertion order, each with a {@link Node}. Immutable.
 * {@link Builder} and the {@code with…} methods create new documents.
 *
 * <p>Values are read through typed {@link Field}s or a {@link Codec}:</p>
 *
 * <pre>{@code
 * Document config = Documents.read(path);
 * Document storage = config.section("storage");
 * String bucket = storage.require(BUCKET);          // fails with "bucket: required"
 * Optional<Integer> port = storage.get(PORT);       // fails with "port: expected integer, got string"
 * }</pre>
 *
 * <p>Errors carry the path inside this document. A document read from a
 * file is the root. A {@link #section(String)} keeps no link to its parent,
 * so its errors start at the section.</p>
 */
public final class Document implements Node {

    private static final Document EMPTY = new Document(Map.of());

    private final Map<String, Node> entries;

    private Document(Map<String, Node> entries) {
        this.entries = entries;
    }

    /** {@return the document without keys} */
    public static Document empty() {
        return EMPTY;
    }

    /** {@return a builder for a new document} */
    public static Builder builder() {
        return new Builder(new LinkedHashMap<>());
    }

    /**
     * {@return a document with these keys}
     *
     * @param entries the keys and nodes, in the map's iteration order
     */
    public static Document of(Map<String, ? extends Node> entries) {
        Builder builder = builder();
        entries.forEach(builder::put);
        return builder.build();
    }

    /**
     * {@return a document with one key}
     *
     * @param key the key
     * @param value its node
     */
    public static Document of(String key, Node value) {
        return builder().put(key, value).build();
    }

    @Override
    public Kind kind() {
        return Kind.OBJECT;
    }

    /** {@return the number of keys} */
    public int size() {
        return entries.size();
    }

    /** {@return whether the document has no keys} */
    public boolean isEmpty() {
        return entries.isEmpty();
    }

    /** {@return the keys in order} */
    public Set<String> keys() {
        return entries.keySet();
    }

    /** {@return the keys and nodes in order, unmodifiable} */
    public Map<String, Node> entries() {
        return entries;
    }

    /**
     * {@return whether the key is present, also when its value is null}
     *
     * @param key the key
     */
    public boolean contains(String key) {
        return entries.containsKey(key);
    }

    /**
     * {@return its node, if present}
     *
     * @param key the key
     */
    public Optional<Node> node(String key) {
        return Optional.ofNullable(entries.get(key));
    }

    /**
     * {@return the value, the field's default, or empty when absent or null}
     *
     * @param field the field
     * @param <T> its type
     * @throws DocumentException when the value does not fit the field
     */
    public <T> Optional<T> get(Field<T> field) {
        return field.readFrom(this);
    }

    /**
     * {@return the value or the field's default}
     *
     * @param field the field
     * @param <T> its type
     * @throws DocumentException when absent without default, or when the value does not fit
     */
    public <T> T require(Field<T> field) {
        return field.requireFrom(this);
    }

    /**
     * {@return the value, or empty when absent or null}
     *
     * @param key the key
     * @param codec the codec of the value
     * @param <T> the type
     * @throws DocumentException when the value does not fit
     */
    public <T> Optional<T> get(String key, Codec<T> codec) {
        return Field.of(key, codec).readFrom(this);
    }

    /**
     * {@return the value of a key}
     *
     * @param key the key
     * @param codec the codec of the value
     * @param <T> the type
     * @throws DocumentException when absent or when the value does not fit
     */
    public <T> T require(String key, Codec<T> codec) {
        return Field.of(key, codec).requireFrom(this);
    }

    /**
     * A nested object, for reading configuration sections.
     *
     * @param key the key
     * @return the object, or an empty document when absent or null
     * @throws DocumentException when the value is not an object
     */
    public Document section(String key) {
        Node node = entries.get(key);
        if (node == null || node.isNull()) {
            return EMPTY;
        }
        if (node instanceof Document section) {
            return section;
        }
        throw DocumentException.wrongType("object", node).within(key);
    }

    /**
     * Decodes the whole document, for example into a record.
     *
     * @param codec the codec
     * @param <T> the type
     * @return the value
     */
    @Override
    public <T> T decode(Codec<T> codec) {
        return codec.decode(this);
    }

    /**
     * {@return a copy with the key set, where an existing key keeps its position}
     *
     * @param key the key
     * @param value its node
     */
    public Document with(String key, Node value) {
        return toBuilder().put(key, value).build();
    }

    /**
     * {@return a copy with the field set}
     *
     * @param field the field
     * @param value the value
     * @param <T> its type
     */
    public <T> Document with(Field<T> field, T value) {
        return toBuilder().put(field, value).build();
    }

    /**
     * {@return a copy without the key}
     *
     * @param key the key
     */
    public Document without(String key) {
        if (!entries.containsKey(key)) {
            return this;
        }
        return toBuilder().remove(key).build();
    }

    /**
     * Lays another document over this one: its keys win, and where both hold
     * an object the two are merged in the same way. Useful for defaults:
     * {@code defaults.merge(fromFile)}.
     *
     * @param overlay the document whose values win
     * @return the merged document
     */
    public Document merge(Document overlay) {
        Builder merged = toBuilder();
        overlay.entries.forEach((key, value) -> {
            Node existing = entries.get(key);
            if (existing instanceof Document base && value instanceof Document top) {
                merged.put(key, base.merge(top));
            } else {
                merged.put(key, value);
            }
        });
        return merged.build();
    }

    /** {@return a builder starting with this document's entries} */
    public Builder toBuilder() {
        return new Builder(new LinkedHashMap<>(entries));
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Document document && entries.equals(document.entries);
    }

    @Override
    public int hashCode() {
        return entries.hashCode();
    }

    /** {@return the document as compact JSON, for debugging} */
    @Override
    public String toString() {
        return NodePrinter.print(this);
    }

    /** Builds a {@link Document}. Not thread-safe. */
    public static final class Builder {

        private final LinkedHashMap<String, Node> entries;

        private Builder(LinkedHashMap<String, Node> entries) {
            this.entries = entries;
        }

        /**
         * {@return this builder}
         *
         * @param key the key
         * @param value its node
         */
        public Builder put(String key, Node value) {
            entries.put(Objects.requireNonNull(key, "key"), Objects.requireNonNull(value, "value"));
            return this;
        }

        /**
         * {@return this builder}
         *
         * @param field the field
         * @param value its value, {@code null} removes the key
         * @param <T> its type
         */
        public <T> Builder put(Field<T> field, T value) {
            if (value == null) {
                return remove(field.name());
            }
            return put(field.name(), field.encode(value));
        }

        /**
         * {@return this builder}
         *
         * @param key the key
         * @param value a string
         */
        public Builder put(String key, String value) {
            return put(key, value == null ? NullNode.INSTANCE : StringNode.of(value));
        }

        /**
         * {@return this builder}
         *
         * @param key the key
         * @param value a whole number
         */
        public Builder put(String key, long value) {
            return put(key, NumberNode.of(value));
        }

        /**
         * {@return this builder}
         *
         * @param key the key
         * @param value a finite number
         */
        public Builder put(String key, double value) {
            return put(key, NumberNode.of(value));
        }

        /**
         * {@return this builder}
         *
         * @param key the key
         * @param value a boolean
         */
        public Builder put(String key, boolean value) {
            return put(key, BooleanNode.of(value));
        }

        /**
         * {@return this builder, unchanged when the key is already present}
         *
         * @param field the field
         * @param value its value
         * @param <T> its type
         */
        public <T> Builder putIfAbsent(Field<T> field, T value) {
            if (!entries.containsKey(field.name())) {
                put(field, value);
            }
            return this;
        }

        /**
         * {@return this builder}
         *
         * @param document the document whose entries are copied over
         */
        public Builder putAll(Document document) {
            entries.putAll(document.entries);
            return this;
        }

        /**
         * {@return this builder}
         *
         * @param key the key
         */
        public Builder remove(String key) {
            entries.remove(key);
            return this;
        }

        /**
         * {@return whether the key is set}
         *
         * @param key the key
         */
        public boolean contains(String key) {
            return entries.containsKey(key);
        }

        /** {@return the document} */
        public Document build() {
            if (entries.isEmpty()) {
                return EMPTY;
            }
            return new Document(Collections.unmodifiableMap(new LinkedHashMap<>(entries)));
        }
    }
}
