package dev.voldechse.replayframework.core.inspect.remote;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import dev.voldechse.replayframework.api.diagnostics.inspect.InspectionOverview;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketDetail;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketField;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketPage;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketQuery;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketRef;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketSummary;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.Base64;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

/**
 * The messages of the inspector, as {@code schema/inspector.schema.json}
 * describes them: reads the requests of browsers and writes the answers.
 */
final class InspectorProtocol {

    private static final int DEFAULT_LIMIT = 100;

    /** What a browser asks for; {@code request} numbers the question. */
    sealed interface Request {

        long request();

        record Overview(long request) implements Request {
        }

        record Packets(long request, PacketQuery query) implements Request {
        }

        record Packet(long request, PacketRef ref) implements Request {
        }
    }

    private InspectorProtocol() {
    }

    static Request read(String message) throws IOException {
        try {
            JsonObject object = JsonParser.parseString(message).getAsJsonObject();
            long request = whole(object, "request");
            String type = object.get("type").getAsString();
            return switch (type) {
                case "overview" -> new Request.Overview(request);
                case "packets" -> new Request.Packets(request, query(object.getAsJsonObject("query")));
                case "packet" -> new Request.Packet(request, ref(object.getAsJsonObject("ref")));
                default -> throw new IOException("unknown request: " + type);
            };
        } catch (JsonParseException | IllegalStateException | IllegalArgumentException | ArithmeticException
                | NullPointerException | ClassCastException | UnsupportedOperationException exception) {
            throw new IOException("the request cannot be read", exception);
        }
    }

    static String overview(long request, InspectionOverview overview) {
        JsonObject value = new JsonObject();
        value.addProperty("replayId", overview.replayId().value().toString());
        value.addProperty("durationNanos", overview.durationNanos());
        JsonArray tracks = new JsonArray();
        for (InspectionOverview.InspectedTrack track : overview.tracks()) {
            JsonObject entry = new JsonObject();
            entry.addProperty("id", track.id());
            entry.addProperty("kind", track.kind());
            track.world().ifPresent(world -> entry.addProperty("world", world));
            entry.addProperty("label", track.label());
            entry.addProperty("segments", track.segments());
            tracks.add(entry);
        }
        value.add("tracks", tracks);
        JsonArray types = new JsonArray();
        for (InspectionOverview.PacketType type : overview.packetTypes()) {
            JsonObject entry = new JsonObject();
            entry.addProperty("id", type.id());
            entry.addProperty("name", type.name());
            types.add(entry);
        }
        value.add("packetTypes", types);
        overview.decodingUnavailable().ifPresent(reason -> value.addProperty("decodingUnavailable", reason));
        return answer("overview", request, "overview", value);
    }

    static String page(long request, PacketPage page) {
        JsonObject value = new JsonObject();
        JsonArray packets = new JsonArray();
        page.packets().forEach(packet -> packets.add(summary(packet)));
        value.add("packets", packets);
        page.next().ifPresent(next -> value.add("next", position(next)));
        return answer("packets", request, "page", value);
    }

    static String detail(long request, PacketDetail detail) {
        JsonObject value = new JsonObject();
        value.add("summary", summary(detail.summary()));
        detail.world().ifPresent(world -> value.addProperty("world", world));
        value.addProperty("payload", Base64.getEncoder().encodeToString(detail.payload()));
        value.addProperty("payloadTruncated", detail.payloadTruncated());
        detail.fields().ifPresent(fields -> value.add("fields", field(fields)));
        detail.undecoded().ifPresent(reason -> value.addProperty("undecoded", reason));
        return answer("packet", request, "packet", value);
    }

    static String error(long request, String message) {
        JsonObject object = new JsonObject();
        object.addProperty("type", "error");
        object.addProperty("request", request);
        object.addProperty("message", message);
        return object.toString();
    }

    static String ended(String reason) {
        JsonObject object = new JsonObject();
        object.addProperty("type", "ended");
        object.addProperty("reason", reason);
        return object.toString();
    }

    private static String answer(String type, long request, String key, JsonObject value) {
        JsonObject object = new JsonObject();
        object.addProperty("type", type);
        object.addProperty("request", request);
        object.add(key, value);
        return object.toString();
    }

    private static JsonObject summary(PacketSummary packet) {
        JsonObject object = new JsonObject();
        object.add("ref", position(packet.ref()));
        object.addProperty("elapsedNanos", packet.elapsedNanos());
        object.addProperty("serverTick", packet.serverTick());
        object.addProperty("sequence", packet.sequence());
        object.addProperty("packetId", packet.packetId());
        object.addProperty("name", packet.name());
        packet.disposition().ifPresent(disposition -> object.addProperty("disposition", disposition));
        object.addProperty("payloadBytes", packet.payloadBytes());
        return object;
    }

    private static JsonObject position(PacketRef ref) {
        JsonObject object = new JsonObject();
        object.addProperty("track", ref.track());
        object.addProperty("segment", ref.segment());
        object.addProperty("frame", ref.frame());
        return object;
    }

    private static JsonObject field(PacketField field) {
        JsonObject object = new JsonObject();
        object.addProperty("name", field.name());
        object.addProperty("type", field.type());
        field.value().ifPresent(value -> object.addProperty("value", value));
        JsonArray children = new JsonArray();
        field.children().forEach(child -> children.add(field(child)));
        object.add("children", children);
        object.addProperty("truncated", field.truncated());
        return object;
    }

    private static PacketQuery query(JsonObject object) {
        Set<Integer> ids = new HashSet<>();
        if (object.has("packetIds")) {
            for (JsonElement id : object.getAsJsonArray("packetIds")) {
                ids.add(new BigDecimal(id.getAsString()).intValueExact());
            }
        }
        return new PacketQuery(
                number(object, "track"),
                object.has("fromNanos") ? whole(object, "fromNanos") : 0L,
                object.has("toNanos") ? whole(object, "toNanos") : Long.MAX_VALUE,
                ids,
                object.has("resumeAt") ? Optional.of(ref(object.getAsJsonObject("resumeAt"))) : Optional.empty(),
                object.has("limit") ? number(object, "limit") : DEFAULT_LIMIT);
    }

    private static PacketRef ref(JsonObject object) {
        return new PacketRef(number(object, "track"), number(object, "segment"), number(object, "frame"));
    }

    private static int number(JsonObject object, String key) {
        return Math.toIntExact(whole(object, key));
    }

    private static long whole(JsonObject object, String key) {
        long value = new BigDecimal(object.get(key).getAsString()).longValueExact();
        if (value < 0) {
            throw new IllegalArgumentException(key + " must not be negative");
        }
        return value;
    }
}
