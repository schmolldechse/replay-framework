package dev.voldechse.replayframework.api.document.format.json;

import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.google.gson.stream.JsonWriter;
import com.google.gson.stream.MalformedJsonException;
import dev.voldechse.replayframework.api.document.DocumentException;
import dev.voldechse.replayframework.api.document.format.DocumentFormat;
import dev.voldechse.replayframework.api.document.format.DuplicateKeys;
import dev.voldechse.replayframework.api.document.format.ParseOptions;
import dev.voldechse.replayframework.api.document.format.Style;
import dev.voldechse.replayframework.api.document.node.ArrayNode;
import dev.voldechse.replayframework.api.document.node.BooleanNode;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.node.Node;
import dev.voldechse.replayframework.api.document.node.NullNode;
import dev.voldechse.replayframework.api.document.node.NumberNode;
import dev.voldechse.replayframework.api.document.node.StringNode;

import java.io.EOFException;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/**
 * JSON after RFC 8259, strictly: no comments, no single quotes, no trailing
 * commas, no {@code NaN}. Built on Gson's streaming reader and writer; no
 * Gson type appears in its signatures.
 *
 * <pre>{@code
 * DocumentFormat json = JsonFormat.standard();
 * DocumentFormat untrusted = json.withOptions(ParseOptions.DEFAULT.withMaxDepth(32).withMaxLength(65536));
 * }</pre>
 *
 * <p>{@link Style#COMPACT} writes numbers as they were given ({@code 1},
 * {@code 1.0}, like Gson) and does not escape HTML; {@link Style#PRETTY}
 * indents by two spaces with {@code \n}.</p>
 */
public final class JsonFormat implements DocumentFormat {

    private static final JsonFormat STANDARD = new JsonFormat(ParseOptions.DEFAULT);

    /** Numbers whose exponent lies within this range are written without exponent in canonical style. */
    private static final int PLAIN_SCALE_LIMIT = 64;

    private final ParseOptions options;

    private JsonFormat(ParseOptions options) {
        this.options = options;
    }

    /** {@return JSON with {@link ParseOptions#DEFAULT}} */
    public static JsonFormat standard() {
        return STANDARD;
    }

    @Override
    public String name() {
        return "json";
    }

    @Override
    public String fileExtension() {
        return "json";
    }

    @Override
    public ParseOptions options() {
        return options;
    }

    @Override
    public JsonFormat withOptions(ParseOptions options) {
        return new JsonFormat(Objects.requireNonNull(options, "options"));
    }

    @Override
    public Node read(Reader reader) throws IOException {
        JsonReader json = new JsonReader(new GuardedReader(reader, options.maxLength()));
        json.setStrictness(Strictness.STRICT);
        json.setNestingLimit(Integer.MAX_VALUE);
        try {
            Node root = readValue(json, 0);
            if (!options.allowTrailingData()) {
                JsonToken next;
                try {
                    next = json.peek();
                } catch (MalformedJsonException trailing) {
                    throw DocumentException.syntax("unexpected data after the value " + location(json), trailing);
                }
                if (next != JsonToken.END_DOCUMENT) {
                    throw DocumentException.syntax("unexpected data after the value " + location(json), null);
                }
            }
            return root;
        } catch (MalformedJsonException | EOFException malformed) {
            throw DocumentException.syntax(clean(malformed.getMessage()), malformed);
        } catch (IllegalStateException | NumberFormatException malformed) {
            throw DocumentException.syntax(clean(malformed.getMessage()) + " " + location(json), malformed);
        }
    }

    private Node readValue(JsonReader json, int depth) throws IOException {
        return switch (json.peek()) {
            case BEGIN_OBJECT -> readObject(json, enter(json, depth));
            case BEGIN_ARRAY -> readArray(json, enter(json, depth));
            case STRING -> StringNode.of(json.nextString());
            case NUMBER -> NumberNode.of(new BigDecimal(json.nextString()));
            case BOOLEAN -> BooleanNode.of(json.nextBoolean());
            case NULL -> {
                json.nextNull();
                yield NullNode.INSTANCE;
            }
            default -> throw DocumentException.syntax("unexpected " + json.peek() + " " + location(json), null);
        };
    }

    private int enter(JsonReader json, int depth) {
        if (depth >= options.maxDepth()) {
            throw DocumentException.limit("nesting deeper than " + options.maxDepth() + " " + location(json));
        }
        return depth + 1;
    }

    private Document readObject(JsonReader json, int depth) throws IOException {
        json.beginObject();
        Document.Builder document = Document.builder();
        Set<String> seen = options.duplicateKeys() == DuplicateKeys.REJECT ? new HashSet<>() : null;
        while (json.hasNext()) {
            String key = json.nextName();
            if (seen != null && !seen.add(key)) {
                throw DocumentException.syntax("duplicate key \"" + key + "\" " + location(json), null);
            }
            if (seen == null) {
                document.remove(key);
            }
            document.put(key, readValue(json, depth));
        }
        json.endObject();
        return document.build();
    }

    private ArrayNode readArray(JsonReader json, int depth) throws IOException {
        json.beginArray();
        List<Node> elements = new ArrayList<>();
        while (json.hasNext()) {
            elements.add(readValue(json, depth));
        }
        json.endArray();
        return new ArrayNode(elements);
    }

    private static String location(JsonReader json) {
        String described = json.toString();
        int at = described.indexOf(" at ");
        return at < 0 ? "" : described.substring(at + 1);
    }

    private static String clean(String message) {
        if (message == null) {
            return "malformed JSON";
        }
        int troubleshooting = message.indexOf("\nSee ");
        return troubleshooting < 0 ? message : message.substring(0, troubleshooting);
    }

    @Override
    public void write(Node node, Style style, Writer writer) throws IOException {
        Objects.requireNonNull(node, "node");
        Objects.requireNonNull(style, "style");
        JsonWriter json = new JsonWriter(writer);
        json.setHtmlSafe(false);
        json.setSerializeNulls(true);
        json.setStrictness(Strictness.STRICT);
        if (style == Style.PRETTY) {
            json.setIndent("  ");
        }
        writeValue(json, node, style == Style.CANONICAL);
        json.flush();
    }

    private static void writeValue(JsonWriter json, Node node, boolean canonical) throws IOException {
        switch (node) {
            case Document document -> {
                json.beginObject();
                Map<String, Node> entries = canonical ? new TreeMap<>(document.entries()) : document.entries();
                for (Map.Entry<String, Node> entry : entries.entrySet()) {
                    json.name(entry.getKey());
                    writeValue(json, entry.getValue(), canonical);
                }
                json.endObject();
            }
            case ArrayNode array -> {
                json.beginArray();
                for (Node element : array) {
                    writeValue(json, element, canonical);
                }
                json.endArray();
            }
            case StringNode string -> json.value(string.value());
            case NumberNode number -> json.jsonValue(canonical ? canonical(number.value()) : plain(number.value()));
            case BooleanNode bool -> json.value(bool.value());
            case NullNode ignored -> json.nullValue();
        }
    }

    /**
     * A number as Gson writes it: a whole number without a fraction, such as
     * a {@code long}, in digits; any other as a double would print it, when
     * that is exactly this number: {@code 1.0E-5}, not {@code 0.000010}. A
     * number with more digits than a double keeps is written as it is.
     *
     * <p>A double that prints with exactly as many fraction digits as its
     * exponent, such as {@code 1.6777216E7}, cannot be told from a whole
     * number and is written in digits, {@code 16777216}: the same value.</p>
     */
    private static String plain(BigDecimal value) {
        if (value.scale() == 0) {
            return value.toPlainString();
        }
        double asDouble = value.doubleValue();
        if (Double.isFinite(asDouble)) {
            String shortest = Double.toString(asDouble);
            if (new BigDecimal(shortest).equals(value)) {
                return shortest;
            }
        }
        return value.toString();
    }

    private static String canonical(BigDecimal value) {
        if (value.signum() == 0) {
            return "0";
        }
        BigDecimal stripped = value.stripTrailingZeros();
        int scale = stripped.scale();
        return scale >= -PLAIN_SCALE_LIMIT && scale <= PLAIN_SCALE_LIMIT
                ? stripped.toPlainString()
                : stripped.toString();
    }

    /** Skips a leading byte order mark and enforces the length limit. */
    private static final class GuardedReader extends Reader {

        private final Reader delegate;
        private final long maxLength;
        private long consumed;
        private boolean started;

        private GuardedReader(Reader delegate, long maxLength) {
            this.delegate = Objects.requireNonNull(delegate, "reader");
            this.maxLength = maxLength;
        }

        @Override
        public int read(char[] buffer, int offset, int length) throws IOException {
            int count = delegate.read(buffer, offset, length);
            if (count <= 0) {
                return count;
            }
            if (!started) {
                started = true;
                if (buffer[offset] == '﻿') {
                    System.arraycopy(buffer, offset + 1, buffer, offset, count - 1);
                    count--;
                    if (count == 0) {
                        return read(buffer, offset, length);
                    }
                }
            }
            consumed += count;
            if (consumed > maxLength) {
                throw DocumentException.limit("longer than " + maxLength + " characters");
            }
            return count;
        }

        @Override
        public void close() throws IOException {
            delegate.close();
        }
    }
}
