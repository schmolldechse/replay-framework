package dev.voldechse.replayframework.format.internal;

import dev.voldechse.replayframework.api.document.Codec;
import dev.voldechse.replayframework.api.document.DocumentException;
import dev.voldechse.replayframework.api.document.Field;
import dev.voldechse.replayframework.api.document.format.Style;
import dev.voldechse.replayframework.api.document.format.json.JsonFormat;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.node.Node;
import dev.voldechse.replayframework.api.document.node.NumberNode;
import dev.voldechse.replayframework.format.CorruptReplayArtifactException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.Optional;

/**
 * JSON of the replay format, through the document kit: each document has a
 * codec, usually a record mapped by
 * {@link dev.voldechse.replayframework.api.document.codec.reflect.RecordCodec}.
 *
 * <p>Reading is strict about the syntax and tolerant about the content:</p>
 * <ul>
 *     <li>the bytes must be valid UTF-8 and one strict JSON object, without
 *     duplicate keys or trailing values, so that every reader sees the same
 *     document;</li>
 *     <li>unknown fields are ignored, so that a document of a newer framework
 *     stays readable as far as its fields are known. Each document decides
 *     which fields it requires.</li>
 * </ul>
 *
 * <p>Writing is deterministic: fields in record order, {@code null} fields
 * left out, no HTML escaping, numbers as Gson wrote them before.</p>
 *
 * <p>Not API: the package is internal to the replay format.</p>
 */
public final class Json {

    private static final JsonFormat FORMAT = JsonFormat.standard();

    private Json() {
    }

    /**
     * @param value a document
     * @param codec its codec
     * @param <T> the document type
     * @return the document as compact UTF-8 JSON
     */
    public static <T> byte[] encode(T value, Codec<T> codec) {
        Objects.requireNonNull(value, "value");
        return encode(codec.encode(value));
    }

    /**
     * @param node a value
     * @return it as compact UTF-8 JSON
     */
    public static byte[] encode(Node node) {
        return FORMAT.write(node, Style.COMPACT).getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Parses the bytes of a document and checks its syntax.
     *
     * @param bytes UTF-8 JSON
     * @param what the name of the document for error messages
     * @return the top-level object
     * @throws CorruptReplayArtifactException when the bytes are not one strict JSON object
     */
    public static Document parse(byte[] bytes, String what) throws CorruptReplayArtifactException {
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
        Node node;
        try {
            node = FORMAT.read(text);
        } catch (DocumentException exception) {
            throw new CorruptReplayArtifactException(what + " is not valid JSON: " + exception.getMessage(), exception);
        }
        if (!(node instanceof Document document)) {
            throw new CorruptReplayArtifactException(what + " is not a JSON object");
        }
        return document;
    }

    /**
     * Maps a parsed document to its value.
     *
     * @param node the parsed document or one of its values
     * @param codec its codec
     * @param what the name of the document for error messages
     * @param <T> the document type
     * @return the value
     * @throws CorruptReplayArtifactException when a known field is absent or has the wrong type
     */
    public static <T> T decode(Node node, Codec<T> codec, String what)
            throws CorruptReplayArtifactException {
        try {
            return codec.decode(node);
        } catch (DocumentException exception) {
            throw new CorruptReplayArtifactException(what + " has invalid fields: " + exception.getMessage(), exception);
        }
    }

    /**
     * Reads one required field of a parsed document.
     *
     * @param document the parsed document
     * @param field the field
     * @param what the name of the document for error messages
     * @param <T> the field type
     * @return the value
     * @throws CorruptReplayArtifactException when it is absent or has the wrong type
     */
    public static <T> T decode(Document document, Field<T> field, String what)
            throws CorruptReplayArtifactException {
        try {
            return document.require(field);
        } catch (DocumentException exception) {
            throw new CorruptReplayArtifactException(what + " has invalid fields: " + exception.getMessage(), exception);
        }
    }

    /**
     * Returns a required field of a decoded document.
     *
     * @param value the field value, {@code null} when absent
     * @param what the name of the document for error messages
     * @param field the field name
     * @param <T> the field type
     * @return the value
     * @throws CorruptReplayArtifactException when it is absent
     */
    public static <T> T required(T value, String what, String field) throws CorruptReplayArtifactException {
        if (value == null) {
            throw new CorruptReplayArtifactException(what + " is missing the field " + field);
        }
        return value;
    }

    /**
     * Requires keys that the codec alone would read as empty, such as lists.
     *
     * @param document the parsed document
     * @param what the name of the document for error messages
     * @param keys the keys that must be present and not {@code null}
     * @throws CorruptReplayArtifactException when one is absent
     */
    public static void requireKeys(Document document, String what, String... keys)
            throws CorruptReplayArtifactException {
        for (String key : keys) {
            if (document.node(key).filter(node -> !node.isNull()).isEmpty()) {
                throw new CorruptReplayArtifactException(what + " is missing the field " + key);
            }
        }
    }

    /**
     * Reads an integer field of the document, for the fields that decide how
     * the rest of a document is read.
     *
     * @param document the parsed document
     * @param field the key
     * @param what the name of the document for error messages
     * @return the value, or empty when the field is absent
     * @throws CorruptReplayArtifactException when it is not an integer
     */
    public static Optional<Integer> integer(Document document, String field, String what)
            throws CorruptReplayArtifactException {
        Optional<Node> node = document.node(field);
        if (node.isEmpty()) {
            return Optional.empty();
        }
        if (node.get() instanceof NumberNode number) {
            try {
                return Optional.of(number.value().intValueExact());
            } catch (ArithmeticException exception) {
                throw new CorruptReplayArtifactException(what + " field " + field + " is not an integer", exception);
            }
        }
        throw new CorruptReplayArtifactException(what + " field " + field + " is not an integer");
    }
}
