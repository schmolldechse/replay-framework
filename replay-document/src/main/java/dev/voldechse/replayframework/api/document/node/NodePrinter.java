package dev.voldechse.replayframework.api.document.node;

import com.google.gson.stream.JsonWriter;

import java.io.IOException;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.util.Map;

/**
 * Compact JSON for {@code toString()} of nodes, so the core needs no format
 * package. Reading and writing documents goes through {@code format}.
 */
final class NodePrinter {

    private NodePrinter() {
    }

    static String print(Node node) {
        StringWriter text = new StringWriter();
        try {
            JsonWriter json = new JsonWriter(text);
            json.setHtmlSafe(false);
            json.setSerializeNulls(true);
            write(json, node);
            json.flush();
        } catch (IOException impossible) {
            throw new UncheckedIOException(impossible);
        }
        return text.toString();
    }

    private static void write(JsonWriter json, Node node) throws IOException {
        switch (node) {
            case Document document -> {
                json.beginObject();
                for (Map.Entry<String, Node> entry : document.entries().entrySet()) {
                    json.name(entry.getKey());
                    write(json, entry.getValue());
                }
                json.endObject();
            }
            case ArrayNode array -> {
                json.beginArray();
                for (Node element : array) {
                    write(json, element);
                }
                json.endArray();
            }
            case StringNode string -> json.value(string.value());
            case NumberNode number -> json.jsonValue(number.value().toString());
            case BooleanNode bool -> json.value(bool.value());
            case NullNode ignored -> json.nullValue();
        }
    }
}
