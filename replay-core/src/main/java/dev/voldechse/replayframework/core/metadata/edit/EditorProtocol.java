package dev.voldechse.replayframework.core.metadata.edit;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import dev.voldechse.replayframework.api.metadata.editor.MetadataProposal;
import dev.voldechse.replayframework.core.remote.SessionProtocol;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;

/**
 * The protocol of the metadata editor, as {@code schema/editor.schema.json}
 * describes it. A browser reads and proposes; nothing it sends writes
 * anything. The answer to {@code await} comes when the proposal has been
 * confirmed, dropped or replaced.
 */
final class EditorProtocol implements SessionProtocol {

    private final MetadataDesk desk;
    private final Runnable closed;

    EditorProtocol(MetadataDesk desk, Runnable closed) {
        this.desk = Objects.requireNonNull(desk, "desk");
        this.closed = Objects.requireNonNull(closed, "closed");
    }

    @Override
    public String route() {
        return "e";
    }

    @Override
    public String purpose() {
        return "edit";
    }

    @Override
    public Query read(String type, JsonObject request) throws IOException {
        return switch (type) {
            case "overview" -> () -> desk.view()
                    .thenApply(view -> Reply.of("overview", "overview", overview(view)));
            case "history" -> {
                OptionalLong before = request.has("before")
                        ? OptionalLong.of(whole(request, "before"))
                        : OptionalLong.empty();
                yield () -> desk.history(before)
                        .thenApply(history -> Reply.of("history", "history", history(history)));
            }
            case "propose" -> {
                MetadataDesk.Draft draft = draft(request.getAsJsonObject("draft"));
                yield () -> desk.propose(draft)
                        .thenApply(proposal -> Reply.of("proposal", "proposal", proposal(proposal)));
            }
            case "await" -> {
                String code = text(request.get("code"));
                yield () -> desk.outcome(code)
                        .thenApply(resolution -> Reply.of("resolved", "resolution", resolution(resolution)));
            }
            default -> throw new IOException("unknown request: " + type);
        };
    }

    @Override
    public String failureMessage() {
        return "the metadata cannot be read; see the server log";
    }

    @Override
    public void close() {
        desk.close();
        closed.run();
    }

    private static JsonObject overview(MetadataDesk.View view) {
        JsonObject value = new JsonObject();
        value.addProperty("replayId", view.replayId().value().toString());
        value.addProperty("title", view.title());
        value.addProperty("description", view.description());
        value.addProperty("revision", view.revision());
        JsonArray fields = new JsonArray();
        for (MetadataDesk.Field field : view.fields()) {
            JsonObject entry = new JsonObject();
            entry.addProperty("key", field.key());
            entry.addProperty("kind", field.kind().name());
            entry.add("options", strings(field.options()));
            field.json().ifPresent(json -> entry.addProperty("value", json));
            fields.add(entry);
        }
        value.add("fields", fields);
        return value;
    }

    private static JsonObject history(MetadataDesk.History history) {
        JsonObject value = new JsonObject();
        JsonArray revisions = new JsonArray();
        for (MetadataDesk.Revision revision : history.revisions()) {
            JsonObject entry = new JsonObject();
            entry.addProperty("revision", revision.revision());
            entry.addProperty("timestamp", revision.timestamp().toString());
            entry.addProperty("operation", revision.operation().name());
            entry.addProperty("title", revision.title());
            entry.addProperty("description", revision.description());
            JsonObject values = new JsonObject();
            revision.values().forEach(values::addProperty);
            entry.add("values", values);
            entry.add("unreadable", strings(revision.unreadable()));
            revisions.add(entry);
        }
        value.add("revisions", revisions);
        history.next().ifPresent(next -> value.addProperty("next", next));
        return value;
    }

    private static JsonObject proposal(MetadataProposal proposal) {
        JsonObject value = new JsonObject();
        value.addProperty("code", proposal.code());
        value.addProperty("baseRevision", proposal.baseRevision());
        JsonArray changes = new JsonArray();
        proposal.changes().forEach(change -> {
            JsonObject entry = new JsonObject();
            entry.addProperty("field", change.field());
            change.before().ifPresent(before -> entry.addProperty("before", before));
            change.after().ifPresent(after -> entry.addProperty("after", after));
            changes.add(entry);
        });
        value.add("changes", changes);
        return value;
    }

    private static JsonObject resolution(MetadataDesk.Resolution resolution) {
        JsonObject value = new JsonObject();
        value.addProperty("outcome", resolution.outcome().name());
        resolution.revision().ifPresent(revision -> value.addProperty("revision", revision));
        return value;
    }

    private static JsonArray strings(Iterable<String> values) {
        JsonArray array = new JsonArray();
        values.forEach(array::add);
        return array;
    }

    private static MetadataDesk.Draft draft(JsonObject object) {
        Map<String, String> set = new LinkedHashMap<>();
        if (object.has("set")) {
            object.getAsJsonObject("set").entrySet()
                    .forEach(entry -> set.put(entry.getKey(), text(entry.getValue())));
        }
        Set<String> remove = new HashSet<>();
        if (object.has("remove")) {
            object.getAsJsonArray("remove").forEach(name -> remove.add(text(name)));
        }
        return new MetadataDesk.Draft(
                whole(object, "revision"),
                Optional.ofNullable(object.get("title")).map(EditorProtocol::text),
                Optional.ofNullable(object.get("description")).map(EditorProtocol::text),
                set,
                remove);
    }

    private static String text(JsonElement element) {
        if (!(element instanceof JsonPrimitive primitive) || !primitive.isString()) {
            throw new IllegalArgumentException("a string was expected");
        }
        return primitive.getAsString();
    }

    private static long whole(JsonObject object, String key) {
        long value = new BigDecimal(object.get(key).getAsString()).longValueExact();
        if (value < 0) {
            throw new IllegalArgumentException(key + " must not be negative");
        }
        return value;
    }
}
