package dev.voldechse.replayframework.core.recording.session;

import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.query.ReplayPage;
import dev.voldechse.replayframework.api.query.ReplayQuery;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.api.replay.ReplayNotFoundException;
import dev.voldechse.replayframework.api.replay.ReplayStateException;
import dev.voldechse.replayframework.core.port.ReplayRepository;
import dev.voldechse.replayframework.storage.identity.StoreId;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import net.kyori.adventure.key.Key;

/** The catalog of one recording, in memory. */
public class TestCatalog implements ReplayRepository {

    /** The states the row moved to, in order. */
    public final List<RecordingStatus> transitions = new CopyOnWriteArrayList<>();
    /** How many of the next transitions to AVAILABLE fail. */
    public final AtomicInteger availableFailures = new AtomicInteger();
    /** Runs when one of them does. */
    public volatile Runnable onAvailableFailure = () -> {
    };
    private ReplayRow row;

    /** A catalog without a replay. */
    public TestCatalog() {
    }

    /** A catalog that knows a replay already. */
    public TestCatalog(ReplayRow row) {
        this.row = row;
    }

    @Override
    public synchronized ReplayRow create(ReplayCreate command) {
        row = new ReplayRow(
                command.replayId(), command.title(), command.description(), RecordingStatus.INITIALIZING,
                Optional.empty(), Optional.empty(), Optional.empty(),
                command.adapterId(), command.protocolVersion(), command.formatVersion(), command.payloadVersion(),
                Optional.empty(), 0L, 0L, 0L, 0L, 0L, Optional.empty(),
                command.createdAt(), Optional.empty(), Optional.empty(), Document.empty(), 0L, 0L);
        return row;
    }

    @Override
    public synchronized Optional<ReplayRow> find(ReplayId replayId) {
        return Optional.ofNullable(row).filter(known -> known.replayId().equals(replayId));
    }

    @Override
    public synchronized ReplayRow transition(ReplayTransition command) {
        if (find(command.replayId()).filter(known -> known.status() == command.expectedStatus()).isEmpty()) {
            throw new ReplayStateException(command.replayId(), command.expectedStatus());
        }
        if (command.nextStatus() == RecordingStatus.AVAILABLE
                && availableFailures.getAndUpdate(count -> Math.max(0, count - 1)) > 0) {
            onAvailableFailure.run();
            throw new IllegalArgumentException("database is down");
        }
        transitions.add(command.nextStatus());
        row = after(row, command);
        return row;
    }

    /** The row a transition leaves. */
    public static ReplayRow after(ReplayRow row, ReplayTransition command) {
        ReplayMetrics metrics = command.metrics().orElse(new ReplayMetrics(0L, 0L, 0L, 0L, 0L, "0".repeat(64)));
        return new ReplayRow(
                row.replayId(), row.title(), row.description(), command.nextStatus(),
                command.completionReason(), command.failure().map(FailureDetails::code),
                command.failure().map(FailureDetails::description), row.adapterId(),
                row.protocolVersion(), row.formatVersion(), row.payloadVersion(), row.store(),
                metrics.durationNanos(), metrics.totalBytes(), metrics.packetCount(),
                metrics.segmentCount(), metrics.checkpointCount(), Optional.of(metrics.manifestSha256()),
                row.createdAt(), command.startedAt().isPresent() ? command.startedAt() : row.startedAt(),
                command.completedAt(), row.metadata(), row.metadataRevision(), row.entityVersion() + 1L);
    }

    @Override
    public synchronized ReplayRow place(ReplayId replayId, StoreId store) {
        if (find(replayId).filter(known -> known.status() == RecordingStatus.FINALIZING).isEmpty()) {
            throw new ReplayStateException(replayId, RecordingStatus.FINALIZING);
        }
        if (row.store().filter(placed -> !placed.equals(store)).isPresent()) {
            throw new IllegalStateException("placed elsewhere");
        }
        row = in(row, Optional.of(store));
        return row;
    }

    /** The row with another store. */
    public static ReplayRow in(ReplayRow row, Optional<StoreId> store) {
        return new ReplayRow(
                row.replayId(), row.title(), row.description(), row.status(), row.completionReason(),
                row.failureCode(), row.failureDescription(), row.adapterId(), row.protocolVersion(),
                row.formatVersion(), row.payloadVersion(), store, row.durationNanos(), row.totalBytes(),
                row.packetCount(), row.segmentCount(), row.checkpointCount(), row.manifestSha256(),
                row.createdAt(), row.startedAt(), row.completedAt(), row.metadata(), row.metadataRevision(),
                row.entityVersion() + 1L);
    }

    public synchronized ReplayRow row() {
        return row;
    }

    @Override
    public List<String> metadataValues(Key key, int limit) {
        throw new UnsupportedOperationException();
    }

    @Override
    public synchronized ReplayPage<ReplayRow> page(ReplayQuery query) {
        boolean matches = row != null && query.status().filter(status -> status != row.status()).isEmpty();
        return new ReplayPage<>(matches ? List.of(row) : List.of(), Optional.empty());
    }

    @Override
    public synchronized void delete(ReplayId replayId) {
        if (find(replayId).isEmpty()) {
            throw new ReplayNotFoundException(replayId);
        }
        if (find(replayId).filter(known -> known.status() == RecordingStatus.DELETING).isEmpty()) {
            throw new ReplayStateException(replayId, RecordingStatus.DELETING);
        }
        row = null;
    }
}
