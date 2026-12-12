package dev.voldechse.replayframework.core.remote;

import dev.voldechse.replayframework.api.document.format.ParseOptions;
import dev.voldechse.replayframework.api.document.format.Style;
import dev.voldechse.replayframework.api.document.format.json.JsonFormat;
import dev.voldechse.replayframework.api.document.node.Document;
import java.io.IOException;

/** The frame around the messages of every protocol. */
final class SessionMessages {

    /**
     * How deeply a request may nest. Requests are flat; the depth only
     * bounds what a browser can make the server parse.
     */
    static final int MAX_REQUEST_DEPTH = 16;

    private static final JsonFormat JSON = JsonFormat.standard()
            .withOptions(ParseOptions.DEFAULT.withMaxDepth(MAX_REQUEST_DEPTH));

    /** A request as far as every protocol shares it. */
    record Incoming(long request, SessionProtocol.Query query) {
    }

    private SessionMessages() {
    }

    static Incoming read(String message, SessionProtocol protocol) throws IOException {
        try {
            if (!(JSON.read(message) instanceof Document object)) {
                throw new IllegalArgumentException("a request must be an object");
            }
            long request = Requests.number(object.node("request").orElseThrow(
                    () -> new IllegalArgumentException("request is missing"))).longValueExact();
            if (request < 0) {
                throw new IOException("request must not be negative");
            }
            String type = Requests.text(object.node("type").orElseThrow(
                    () -> new IllegalArgumentException("type is missing")));
            return new Incoming(request, protocol.read(type, object));
        } catch (RuntimeException exception) {
            throw new IOException("the request cannot be read", exception);
        }
    }

    static String reply(long request, SessionProtocol.Reply reply) {
        return write(message(reply.type())
                .put("request", request)
                .put(reply.field(), reply.value()));
    }

    static String error(long request, String text) {
        return write(message("error")
                .put("request", request)
                .put("message", Requests.string(text)));
    }

    static String ended(String reason) {
        return write(message("ended").put("reason", Requests.string(reason)));
    }

    private static Document.Builder message(String type) {
        return Document.builder().put("type", type);
    }

    private static String write(Document.Builder message) {
        return JSON.write(message.build(), Style.COMPACT);
    }
}
