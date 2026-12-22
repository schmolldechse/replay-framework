package dev.voldechse.replayframework.core.metadata.edit;

import dev.voldechse.replayframework.api.document.node.ArrayNode;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.node.Node;
import dev.voldechse.replayframework.api.metadata.editor.MetadataProposal;
import dev.voldechse.replayframework.core.async.Background;
import dev.voldechse.replayframework.core.remote.Requests;
import dev.voldechse.replayframework.core.remote.SessionProtocol;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalLong;
import java.util.Set;
import java.util.concurrent.Executor;

/**
 * The protocol of the metadata editor, as {@code schema/editor.schema.json}
 * describes it. A browser reads and proposes; nothing it sends writes
 * anything. The answer to {@code await} comes when the proposal has been
 * confirmed, dropped or replaced.
 */
final class EditorProtocol implements SessionProtocol {

    private final MetadataDesk desk;
    private final Executor executor;
    private final Runnable closed;

    EditorProtocol(MetadataDesk desk, Executor executor, Runnable closed) {
        this.desk = Objects.requireNonNull(desk, "desk");
        this.executor = Objects.requireNonNull(executor, "executor");
        this.closed = Objects.requireNonNull(closed, "closed");
    }

    @Override
    public String route() {
        return "edit";
    }

    @Override
    public String purpose() {
        return "edit";
    }

    @Override
    public Query read(String type, Document request) throws IOException {
        return switch (type) {
            case "overview" -> () -> Background.supply(executor,
                    () -> Reply.of("overview", "overview", overview(desk.view())));
            case "history" -> {
                OptionalLong before = request.contains("before")
                        ? OptionalLong.of(Requests.whole(request, "before"))
                        : OptionalLong.empty();
                yield () -> Background.supply(executor,
                        () -> Reply.of("history", "history", history(desk.history(before))));
            }
            case "propose" -> {
                MetadataDesk.Draft draft = draft(Requests.object(request, "draft"));
                yield () -> Background.supply(executor,
                        () -> Reply.of("proposal", "proposal", proposal(desk.propose(draft))));
            }
            case "await" -> {
                String code = Requests.text(request.node("code").orElse(null));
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

    private static Document overview(MetadataDesk.View view) {
        List<Node> fields = new ArrayList<>();
        for (MetadataDesk.Field field : view.fields()) {
            Document.Builder entry = Document.builder()
                    .put("key", Requests.string(field.key()))
                    .put("type", ShapeDocuments.write(field.shape()));
            field.json().ifPresent(json -> entry.put("value", json));
            fields.add(entry.build());
        }
        return Document.builder()
                .put("replayId", view.replayId().value().toString())
                .put("title", Requests.string(view.title()))
                .put("description", Requests.string(view.description()))
                .put("revision", view.revision())
                .put("fields", ArrayNode.of(fields))
                .build();
    }

    private static Document history(MetadataDesk.History history) {
        List<Node> revisions = new ArrayList<>();
        for (MetadataDesk.Revision revision : history.revisions()) {
            Document.Builder values = Document.builder();
            revision.values().forEach((key, value) -> values.put(key, Requests.string(value)));
            revisions.add(Document.builder()
                    .put("revision", revision.revision())
                    .put("timestamp", revision.timestamp().toString())
                    .put("operation", revision.operation().name())
                    .put("title", Requests.string(revision.title()))
                    .put("description", Requests.string(revision.description()))
                    .put("values", values.build())
                    .put("unreadable", strings(revision.unreadable()))
                    .build());
        }
        Document.Builder value = Document.builder().put("revisions", ArrayNode.of(revisions));
        history.next().ifPresent(next -> value.put("next", next));
        return value.build();
    }

    private static Document proposal(MetadataProposal proposal) {
        List<Node> changes = new ArrayList<>();
        proposal.changes().forEach(change -> {
            Document.Builder entry = Document.builder().put("field", Requests.string(change.field()));
            change.before().ifPresent(before -> entry.put("before", before));
            change.after().ifPresent(after -> entry.put("after", after));
            changes.add(entry.build());
        });
        return Document.builder()
                .put("code", Requests.string(proposal.code()))
                .put("baseRevision", proposal.baseRevision())
                .put("changes", ArrayNode.of(changes))
                .build();
    }

    private static Document resolution(MetadataDesk.Resolution resolution) {
        Document.Builder value = Document.builder().put("outcome", resolution.outcome().name());
        resolution.revision().ifPresent(revision -> value.put("revision", revision));
        return value.build();
    }

    private static ArrayNode strings(Iterable<String> values) {
        List<Node> array = new ArrayList<>();
        values.forEach(value -> array.add(Requests.string(value)));
        return ArrayNode.of(array);
    }

    private static MetadataDesk.Draft draft(Document object) {
        Map<String, String> set = new LinkedHashMap<>();
        if (object.contains("set")) {
            Requests.object(object, "set").entries()
                    .forEach((key, value) -> set.put(key, Requests.text(value)));
        }
        Set<String> remove = new HashSet<>();
        if (object.contains("remove")) {
            Requests.array(object, "remove").forEach(name -> remove.add(Requests.text(name)));
        }
        return new MetadataDesk.Draft(
                Requests.whole(object, "revision"),
                object.node("title").map(Requests::text),
                object.node("description").map(Requests::text),
                set,
                remove);
    }
}
