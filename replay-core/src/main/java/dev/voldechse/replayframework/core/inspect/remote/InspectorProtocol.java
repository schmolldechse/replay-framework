package dev.voldechse.replayframework.core.inspect.remote;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.voldechse.replayframework.api.diagnostics.inspect.InspectionOverview;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketDetail;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketField;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketInspection;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketPage;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketQuery;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketRef;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketSummary;
import dev.voldechse.replayframework.core.remote.SessionProtocol;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.Base64;
import java.util.HashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The protocol of the inspector, as {@code schema/inspector.schema.json}
 * describes it: reads the requests of browsers and answers them from one
 * inspection.
 */
final class InspectorProtocol implements SessionProtocol {

    private static final int DEFAULT_LIMIT = 100;

    private final PacketInspection inspection;
    private final AtomicInteger packetsOpened = new AtomicInteger();

    InspectorProtocol(PacketInspection inspection) {
        this.inspection = Objects.requireNonNull(inspection, "inspection");
    }

    int packetsOpened() {
        return packetsOpened.get();
    }

    @Override
    public String route() {
        return "i";
    }

    @Override
    public String purpose() {
        return "inspect";
    }

    @Override
    public Query read(String type, JsonObject request) throws IOException {
        return switch (type) {
            case "overview" -> () -> CompletableFuture.completedFuture(
                    Reply.of("overview", "overview", overview(inspection.overview())));
            case "packets" -> {
                PacketQuery query = query(request.getAsJsonObject("query"));
                yield () -> inspection.packets(query)
                        .thenApply(page -> Reply.of("packets", "page", page(page)));
            }
            case "packet" -> {
                PacketRef ref = ref(request.getAsJsonObject("ref"));
                yield () -> inspection.packet(ref)
                        .thenApply(detail -> new Reply(
                                "packet", "packet", detail(detail), packetsOpened::incrementAndGet));
            }
            default -> throw new IOException("unknown request: " + type);
        };
    }

    @Override
    public String failureMessage() {
        return "the packets cannot be read; see the server log";
    }

    @Override
    public void close() {
        inspection.close();
    }

    private static JsonObject overview(InspectionOverview overview) {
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
        return value;
    }

    private static JsonObject page(PacketPage page) {
        JsonObject value = new JsonObject();
        JsonArray packets = new JsonArray();
        page.packets().forEach(packet -> packets.add(summary(packet)));
        value.add("packets", packets);
        page.next().ifPresent(next -> value.add("next", position(next)));
        return value;
    }

    private static JsonObject detail(PacketDetail detail) {
        JsonObject value = new JsonObject();
        value.add("summary", summary(detail.summary()));
        detail.world().ifPresent(world -> value.addProperty("world", world));
        value.addProperty("payload", Base64.getEncoder().encodeToString(detail.payload()));
        value.addProperty("payloadTruncated", detail.payloadTruncated());
        detail.fields().ifPresent(fields -> value.add("fields", field(fields)));
        detail.undecoded().ifPresent(reason -> value.addProperty("undecoded", reason));
        return value;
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
