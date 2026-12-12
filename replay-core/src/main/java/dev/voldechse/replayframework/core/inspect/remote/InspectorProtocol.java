package dev.voldechse.replayframework.core.inspect.remote;

import dev.voldechse.replayframework.api.diagnostics.inspect.InspectionOverview;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketDetail;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketField;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketInspection;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketPage;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketQuery;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketRef;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketSummary;
import dev.voldechse.replayframework.api.document.node.ArrayNode;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.node.Node;
import dev.voldechse.replayframework.core.remote.Requests;
import dev.voldechse.replayframework.core.remote.SessionProtocol;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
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
        return "inspect";
    }

    @Override
    public String purpose() {
        return "inspect";
    }

    @Override
    public Query read(String type, Document request) throws IOException {
        return switch (type) {
            case "overview" -> () -> CompletableFuture.completedFuture(
                    Reply.of("overview", "overview", overview(inspection.overview())));
            case "packets" -> {
                PacketQuery query = query(Requests.object(request, "query"));
                yield () -> inspection.packets(query)
                        .thenApply(page -> Reply.of("packets", "page", page(page)));
            }
            case "packet" -> {
                PacketRef ref = ref(Requests.object(request, "ref"));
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

    private static Document overview(InspectionOverview overview) {
        Document.Builder value = Document.builder()
                .put("replayId", overview.replayId().value().toString())
                .put("durationNanos", overview.durationNanos());
        List<Node> tracks = new ArrayList<>();
        for (InspectionOverview.InspectedTrack track : overview.tracks()) {
            Document.Builder entry = Document.builder()
                    .put("id", track.id())
                    .put("kind", Requests.string(track.kind()));
            track.world().ifPresent(world -> entry.put("world", world));
            tracks.add(entry
                    .put("label", Requests.string(track.label()))
                    .put("segments", track.segments())
                    .build());
        }
        value.put("tracks", ArrayNode.of(tracks));
        List<Node> types = new ArrayList<>();
        for (InspectionOverview.PacketType type : overview.packetTypes()) {
            types.add(Document.builder().put("id", type.id()).put("name", Requests.string(type.name())).build());
        }
        value.put("packetTypes", ArrayNode.of(types));
        overview.decodingUnavailable().ifPresent(reason -> value.put("decodingUnavailable", reason));
        return value.build();
    }

    private static Document page(PacketPage page) {
        Document.Builder value = Document.builder()
                .put("packets", ArrayNode.of(page.packets().stream().map(InspectorProtocol::summary).toList()));
        page.next().ifPresent(next -> value.put("next", position(next)));
        return value.build();
    }

    private static Document detail(PacketDetail detail) {
        Document.Builder value = Document.builder().put("summary", summary(detail.summary()));
        detail.world().ifPresent(world -> value.put("world", world));
        value.put("payload", Base64.getEncoder().encodeToString(detail.payload()));
        value.put("payloadTruncated", detail.payloadTruncated());
        detail.fields().ifPresent(fields -> value.put("fields", field(fields)));
        detail.undecoded().ifPresent(reason -> value.put("undecoded", reason));
        return value.build();
    }

    private static Document summary(PacketSummary packet) {
        Document.Builder object = Document.builder()
                .put("ref", position(packet.ref()))
                .put("elapsedNanos", packet.elapsedNanos())
                .put("serverTick", packet.serverTick())
                .put("sequence", packet.sequence())
                .put("packetId", packet.packetId())
                .put("name", Requests.string(packet.name()));
        packet.disposition().ifPresent(disposition -> object.put("disposition", disposition));
        return object.put("payloadBytes", packet.payloadBytes()).build();
    }

    private static Document position(PacketRef ref) {
        return Document.builder()
                .put("track", ref.track())
                .put("segment", ref.segment())
                .put("frame", ref.frame())
                .build();
    }

    private static Document field(PacketField field) {
        Document.Builder object = Document.builder()
                .put("name", Requests.string(field.name()))
                .put("type", Requests.string(field.type()));
        field.value().ifPresent(value -> object.put("value", value));
        return object
                .put("children", ArrayNode.of(field.children().stream().map(InspectorProtocol::field).toList()))
                .put("truncated", field.truncated())
                .build();
    }

    private static PacketQuery query(Document object) {
        Set<Integer> ids = new HashSet<>();
        if (object.contains("packetIds")) {
            for (Node id : Requests.array(object, "packetIds")) {
                ids.add(Requests.number(id).intValueExact());
            }
        }
        return new PacketQuery(
                number(object, "track"),
                object.contains("fromNanos") ? Requests.whole(object, "fromNanos") : 0L,
                object.contains("toNanos") ? Requests.whole(object, "toNanos") : Long.MAX_VALUE,
                ids,
                object.contains("resumeAt")
                        ? Optional.of(ref(Requests.object(object, "resumeAt")))
                        : Optional.empty(),
                object.contains("limit") ? number(object, "limit") : DEFAULT_LIMIT);
    }

    private static PacketRef ref(Document object) {
        return new PacketRef(number(object, "track"), number(object, "segment"), number(object, "frame"));
    }

    private static int number(Document object, String key) {
        return Math.toIntExact(Requests.whole(object, key));
    }
}
