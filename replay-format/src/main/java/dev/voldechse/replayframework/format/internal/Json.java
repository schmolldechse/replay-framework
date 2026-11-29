package dev.voldechse.replayframework.format.internal;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import dev.voldechse.replayframework.format.CorruptReplayArtifactException;
import java.io.IOException;
import java.io.StringReader;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * JSON of the replay format: documents are records that mirror the JSON
 * layout and are mapped by Gson.
 *
 * <p>Reading is strict about the syntax and tolerant about the content:</p>
 * <ul>
 *     <li>the bytes must be valid UTF-8 and one strict JSON object, without
 *     duplicate keys or trailing values, so that every reader sees the same
 *     document;</li>
 *     <li>unknown fields are ignored and absent fields read as {@code null},
 *     so that a document of a newer framework stays readable as far as its
 *     fields are known. Each document decides which fields it requires.</li>
 * </ul>
 *
 * <p>Writing is deterministic: fields in record order, {@code null} fields
 * left out, no HTML escaping.</p>
 *
 * <p>Not API: the package is internal to the replay format.</p>
 */
public final class Json {

    private static final Gson GSON = new GsonBuilder()
            .disableHtmlEscaping()
            .setStrictness(Strictness.STRICT)
            .create();

    private Json() {
    }

    /** Encodes a document as compact UTF-8 JSON. */
    public static byte[] encode(Object document) {
        Objects.requireNonNull(document, "document");
        return GSON.toJson(document).getBytes(StandardCharsets.UTF_8);
    }

    /**
     * A parsed document: its text and its JSON tree.
     *
     * @param text the JSON text
     * @param tree the top-level object
     */
    public record Parsed(String text, JsonObject tree) {
    }

    /**
     * Parses the bytes of a document and checks its syntax.
     *
     * @param bytes UTF-8 JSON
     * @param what the name of the document for error messages
     * @throws CorruptReplayArtifactException when the bytes are not one strict JSON object
     */
    public static Parsed parse(byte[] bytes, String what) throws CorruptReplayArtifactException {
        Objects.requireNonNull(bytes, "bytes");
        String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (CharacterCodingException exception) {
            throw new CorruptReplayArtifactException(what + " is not valid UTF-8", exception);
        }
        try (JsonReader reader = new JsonReader(new StringReader(text))) {
            reader.setStrictness(Strictness.STRICT);
            JsonElement element = read(reader, what);
            if (reader.peek() != JsonToken.END_DOCUMENT) {
                throw new CorruptReplayArtifactException(what + " contains trailing JSON values");
            }
            if (!element.isJsonObject()) {
                throw new CorruptReplayArtifactException(what + " is not a JSON object");
            }
            return new Parsed(text, element.getAsJsonObject());
        } catch (CorruptReplayArtifactException exception) {
            throw exception;
        } catch (IOException | RuntimeException exception) {
            throw new CorruptReplayArtifactException(what + " is not valid JSON", exception);
        }
    }

    /**
     * Maps a parsed document to its record. Gson reads the text again,
     * because its streaming reader is stricter about numbers than its tree.
     *
     * @throws CorruptReplayArtifactException when a known field has the wrong type
     */
    public static <T> T decode(Parsed parsed, Class<T> type, String what)
            throws CorruptReplayArtifactException {
        try {
            return GSON.fromJson(parsed.text(), type);
        } catch (RuntimeException exception) {
            throw new CorruptReplayArtifactException(what + " has invalid fields", exception);
        }
    }

    /**
     * Returns a required document field.
     *
     * @throws CorruptReplayArtifactException when it is absent
     */
    public static <T> T required(T value, String what, String field) throws CorruptReplayArtifactException {
        if (value == null) {
            throw new CorruptReplayArtifactException(what + " is missing the field " + field);
        }
        return value;
    }

    /**
     * Reads an integer field of the tree, for the fields that decide how
     * the rest of a document is read.
     *
     * @return the value, or {@code null} when the field is absent
     * @throws CorruptReplayArtifactException when it is not an integer
     */
    public static Integer integer(JsonObject tree, String field, String what)
            throws CorruptReplayArtifactException {
        JsonElement element = tree.get(field);
        if (element == null) {
            return null;
        }
        if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isNumber()) {
            try {
                return new BigDecimal(element.getAsString()).intValueExact();
            } catch (ArithmeticException | NumberFormatException exception) {
                throw new CorruptReplayArtifactException(what + " field " + field + " is not an integer", exception);
            }
        }
        throw new CorruptReplayArtifactException(what + " field " + field + " is not an integer");
    }

    private static JsonElement read(JsonReader reader, String what) throws IOException {
        return switch (reader.peek()) {
            case BEGIN_OBJECT -> {
                JsonObject object = new JsonObject();
                reader.beginObject();
                while (reader.hasNext()) {
                    String name = reader.nextName();
                    if (object.has(name)) {
                        throw new CorruptReplayArtifactException(what + " has a duplicate field: " + name);
                    }
                    object.add(name, read(reader, what));
                }
                reader.endObject();
                yield object;
            }
            case BEGIN_ARRAY -> {
                JsonArray array = new JsonArray();
                reader.beginArray();
                while (reader.hasNext()) {
                    array.add(read(reader, what));
                }
                reader.endArray();
                yield array;
            }
            case STRING -> new JsonPrimitive(reader.nextString());
            case NUMBER -> new JsonPrimitive(new BigDecimal(reader.nextString()));
            case BOOLEAN -> new JsonPrimitive(reader.nextBoolean());
            case NULL -> {
                reader.nextNull();
                yield JsonNull.INSTANCE;
            }
            default -> throw new CorruptReplayArtifactException(what + " has unexpected JSON: " + reader.peek());
        };
    }
}
