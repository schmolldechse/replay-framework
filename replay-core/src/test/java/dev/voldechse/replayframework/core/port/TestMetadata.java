package dev.voldechse.replayframework.core.port;

import dev.voldechse.replayframework.api.document.format.Style;
import dev.voldechse.replayframework.api.document.format.json.JsonFormat;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.metadata.MetadataRevisionOperation;
import dev.voldechse.replayframework.api.replay.ReplayNotFoundException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.function.UnaryOperator;

/** The metadata of one replay in memory, with its history as the database keeps it. */
public final class TestMetadata implements MetadataRepository {

    /** A change with the state it replaced. Its position is its revision minus one. */
    private record Change(Instant at, MetadataRevisionOperation operation, MetadataSnapshot previous) {
    }

    private final List<Change> changes = new ArrayList<>();
    private MetadataSnapshot current;

    /** The metadata a recording left. */
    public TestMetadata(ReplayId replayId, String title, Document values) {
        this.current = new MetadataSnapshot(replayId, title, "", 0L, values);
    }

    public synchronized MetadataSnapshot current() {
        return current;
    }

    /** Puts other values there without a change, as a plugin of another server or version would have. */
    public synchronized void values(Document values) {
        current = new MetadataSnapshot(
                current.replayId(), current.title(), current.description(), current.revision(), values);
    }

    /** Replaces the values by what a database returns: parsed from JSON text. */
    public synchronized void storeAsJson() {
        values((Document) JsonFormat.standard().read(JsonFormat.standard().write(current.values(), Style.COMPACT)));
    }

    @Override
    public synchronized Optional<MetadataSnapshot> current(ReplayId replayId) {
        return Optional.of(current).filter(state -> state.replayId().equals(replayId));
    }

    @Override
    public synchronized List<MetadataRevisionRow> history(ReplayId replayId, OptionalLong before, int limit) {
        if (current(replayId).isEmpty()) {
            throw new ReplayNotFoundException(replayId);
        }
        List<MetadataRevisionRow> rows = new ArrayList<>();
        long newest = Math.min(changes.size(), before.orElse(Long.MAX_VALUE) - 1);
        for (long revision = newest; revision >= 0 && rows.size() < limit; revision--) {
            MetadataSnapshot state = revision == changes.size() ? current : changes.get((int) revision).previous();
            rows.add(revision == 0
                    ? new MetadataRevisionRow(0L, Instant.EPOCH, MetadataRevisionOperation.RECORDED, state)
                    : new MetadataRevisionRow(
                            revision,
                            changes.get((int) revision - 1).at(),
                            changes.get((int) revision - 1).operation(),
                            state));
        }
        return rows;
    }

    @Override
    public synchronized MetadataSnapshot apply(MetadataWrite command) {
        MetadataSnapshot before = current(command.replayId())
                .orElseThrow(() -> new ReplayNotFoundException(command.replayId()));
        MetadataSnapshot next = command.applyTo(before);
        if (next != before) {
            changes.add(new Change(command.committedAt(), command.operation(), before));
            current = next;
        }
        return next;
    }

    @Override
    public synchronized void record(ReplayId replayId, UnaryOperator<Document> change) {
        values(change.apply(current.values()));
    }
}
