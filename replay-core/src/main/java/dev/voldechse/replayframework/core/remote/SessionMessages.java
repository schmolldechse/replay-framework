package dev.voldechse.replayframework.core.remote;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.math.BigDecimal;

/** The frame around the messages of every protocol. */
final class SessionMessages {

    /** A request as far as every protocol shares it. */
    record Incoming(long request, SessionProtocol.Query query) {
    }

    private SessionMessages() {
    }

    static Incoming read(String message, SessionProtocol protocol) throws IOException {
        try {
            JsonObject object = JsonParser.parseString(message).getAsJsonObject();
            long request = new BigDecimal(object.get("request").getAsString()).longValueExact();
            if (request < 0) {
                throw new IOException("request must not be negative");
            }
            return new Incoming(request, protocol.read(object.get("type").getAsString(), object));
        } catch (RuntimeException exception) {
            throw new IOException("the request cannot be read", exception);
        }
    }

    static String reply(long request, SessionProtocol.Reply reply) {
        JsonObject object = message(reply.type());
        object.addProperty("request", request);
        object.add(reply.field(), reply.value());
        return object.toString();
    }

    static String error(long request, String text) {
        JsonObject object = message("error");
        object.addProperty("request", request);
        object.addProperty("message", text);
        return object.toString();
    }

    static String ended(String reason) {
        JsonObject object = message("ended");
        object.addProperty("reason", reason);
        return object.toString();
    }

    private static JsonObject message(String type) {
        JsonObject object = new JsonObject();
        object.addProperty("type", type);
        return object;
    }
}
