package dev.voldechse.replayframework.core.metadata;

import dev.voldechse.replayframework.api.document.Codec;
import dev.voldechse.replayframework.api.document.DocumentException;
import dev.voldechse.replayframework.api.document.format.Style;
import dev.voldechse.replayframework.api.document.format.json.JsonFormat;
import dev.voldechse.replayframework.api.document.node.Node;
import dev.voldechse.replayframework.api.metadata.ReplayMetadataKey;
import java.util.Objects;

/**
 * Converts metadata values between their key's {@link Codec} and the document nodes that
 * persistence, queries and the relay use. Applies the codec of a key. The service, the editor and
 * the query compiler all use it and encode values the same way.
 */
public final class MetadataValues {

    private static final JsonFormat JSON = JsonFormat.standard();

    private MetadataValues() {
    }

    /**
     * @param key the metadata key
     * @param value a value of the key's type
     * @return the stored node, never JSON null
     * @throws IllegalArgumentException when the value has the wrong type or the codec rejects it
     */
    @SuppressWarnings("unchecked")
    public static Node encode(ReplayMetadataKey<?> key, Object value) {
        Objects.requireNonNull(value, "metadata value");
        if (!key.type().isInstance(value)) {
            throw new IllegalArgumentException(
                    "metadata value does not match key type " + key.type() + ": " + key.key().asString());
        }
        Node node;
        try {
            node = ((Codec<Object>) key.codec()).encode(value);
        } catch (RuntimeException exception) {
            throw invalid(key, exception);
        }
        if (node.isNull()) {
            throw new IllegalArgumentException("metadata codec returned JSON null: " + key.key().asString());
        }
        return node;
    }

    /**
     * @param key the metadata key
     * @param node the stored node
     * @return the value, never {@code null}
     * @throws IllegalArgumentException when the node does not fit the key, the message names the path
     */
    public static Object decode(ReplayMetadataKey<?> key, Node node) {
        Objects.requireNonNull(node, "metadata value node");
        Object value;
        try {
            value = key.codec().decode(node);
        } catch (DocumentException exception) {
            throw invalid(key, exception);
        }
        if (value == null) {
            throw new IllegalArgumentException("metadata codec returned null: " + key.key().asString());
        }
        return value;
    }

    /**
     * @param node a stored value
     * @return it as compact JSON text, as the editor shows it
     */
    public static String text(Node node) {
        return JSON.write(node, Style.COMPACT);
    }

    /**
     * Reads one JSON value, strictly: no duplicate keys, nothing after it.
     *
     * @param name what the text is, for the message
     * @param text JSON text
     * @return the value
     * @throws IllegalArgumentException when the text is not one JSON value
     */
    public static Node parse(String name, String text) {
        try {
            return JSON.read(text);
        } catch (DocumentException exception) {
            throw new IllegalArgumentException(name + " is not valid JSON", exception);
        }
    }

    private static IllegalArgumentException invalid(ReplayMetadataKey<?> key, RuntimeException cause) {
        return new IllegalArgumentException(
                "not a valid value for " + key.key().asString() + ": " + cause.getMessage(), cause);
    }
}
