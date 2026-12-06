package dev.voldechse.replayframework.core.metadata;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import dev.voldechse.replayframework.api.document.ArrayNode;
import dev.voldechse.replayframework.api.document.BooleanNode;
import dev.voldechse.replayframework.api.document.Codec;
import dev.voldechse.replayframework.api.document.Document;
import dev.voldechse.replayframework.api.document.DocumentException;
import dev.voldechse.replayframework.api.document.Node;
import dev.voldechse.replayframework.api.document.NullNode;
import dev.voldechse.replayframework.api.document.NumberNode;
import dev.voldechse.replayframework.api.document.StringNode;
import dev.voldechse.replayframework.api.metadata.ReplayMetadataKey;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Converts metadata values between their key's {@link Codec} and the Gson
 * trees that persistence, queries and the relay still use internally. The
 * one place where a key's codec is applied, so the service, the editor and
 * the query compiler encode alike.
 */
public final class MetadataJson {

    private MetadataJson() {
    }

    /**
     * @param key the metadata key
     * @param value a value of the key's type
     * @return the stored JSON, never JSON null
     * @throws IllegalArgumentException when the value has the wrong type or the codec rejects it
     */
    @SuppressWarnings("unchecked")
    public static JsonElement encode(ReplayMetadataKey<?> key, Object value) {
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
        return toJson(node);
    }

    /**
     * @param key the metadata key
     * @param json the stored JSON
     * @return the value, never {@code null}
     * @throws IllegalArgumentException when the JSON does not fit the key; the message names the path
     */
    public static Object decode(ReplayMetadataKey<?> key, JsonElement json) {
        Objects.requireNonNull(json, "metadata JSON value");
        Object value;
        try {
            value = key.codec().decode(toNode(json));
        } catch (DocumentException exception) {
            throw invalid(key, exception);
        }
        if (value == null) {
            throw new IllegalArgumentException("metadata codec returned null: " + key.key().asString());
        }
        return value;
    }

    /**
     * @param node a document node
     * @return the same value as a Gson tree
     */
    public static JsonElement toJson(Node node) {
        return switch (node) {
            case Document document -> {
                JsonObject object = new JsonObject();
                document.entries().forEach((name, value) -> object.add(name, toJson(value)));
                yield object;
            }
            case ArrayNode array -> {
                JsonArray elements = new JsonArray(array.size());
                for (Node element : array) {
                    elements.add(toJson(element));
                }
                yield elements;
            }
            case StringNode string -> new JsonPrimitive(string.value());
            case NumberNode number -> new JsonPrimitive(number.value());
            case BooleanNode bool -> new JsonPrimitive(bool.value());
            case NullNode ignored -> JsonNull.INSTANCE;
        };
    }

    /**
     * @param json a Gson tree
     * @return the same value as a document node; numbers stay exact
     */
    public static Node toNode(JsonElement json) {
        if (json == null || json.isJsonNull()) {
            return NullNode.INSTANCE;
        }
        if (json.isJsonObject()) {
            Document.Builder document = Document.builder();
            for (Map.Entry<String, JsonElement> entry : json.getAsJsonObject().entrySet()) {
                document.put(entry.getKey(), toNode(entry.getValue()));
            }
            return document.build();
        }
        if (json.isJsonArray()) {
            List<Node> elements = new ArrayList<>(json.getAsJsonArray().size());
            for (JsonElement element : json.getAsJsonArray()) {
                elements.add(toNode(element));
            }
            return new ArrayNode(elements);
        }
        JsonPrimitive primitive = json.getAsJsonPrimitive();
        if (primitive.isBoolean()) {
            return BooleanNode.of(primitive.getAsBoolean());
        }
        if (primitive.isNumber()) {
            return NumberNode.of(new BigDecimal(primitive.getAsString()));
        }
        return StringNode.of(primitive.getAsString());
    }

    private static IllegalArgumentException invalid(ReplayMetadataKey<?> key, RuntimeException cause) {
        return new IllegalArgumentException(
                "not a valid value for " + key.key().asString() + ": " + cause.getMessage(), cause);
    }
}
