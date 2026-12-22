package dev.voldechse.replayframework.core.replay.removal;

import dev.voldechse.replayframework.api.event.ReplayEventPublisher;
import dev.voldechse.replayframework.api.failure.ReplayStorageException;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.query.ReplayPage;
import dev.voldechse.replayframework.api.query.ReplayQuery;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.api.replay.ReplayNotFoundException;
import dev.voldechse.replayframework.api.replay.ReplayStateException;
import dev.voldechse.replayframework.core.artifact.ReplayStores;
import dev.voldechse.replayframework.core.async.Background;
import dev.voldechse.replayframework.core.async.Periodic;
import dev.voldechse.replayframework.core.port.ReplayRepository;
import dev.voldechse.replayframework.storage.ReplayStorage;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * The one way a replay is deleted: its catalog row says {@code DELETING},
 * what the servers keep of it goes, then its files, then the row.
 *
 * <p>A deletion that did not get to its end, because a store went away or a
 * server stopped, is taken up again by any server that reaches the store. It
 * never starts one: that a replay goes is decided by whoever calls
 * {@link #remove}.</p>
 */
public final class ReplayRemoval implements AutoCloseable {
    private static final System.Logger LOGGER = System.getLogger(ReplayRemoval.class.getName());

    private final ReplayRepository catalog;
    private final ReplayStores stores;
    private final LocalReplays local;
    private final Consumer<ReplayEventPublisher.ReplayEvent> events;
    private final Clock clock;
    private final Periodic periodic = new Periodic();
    /** The deletions that run on this server; a second caller waits for the first. */
    private final Map<ReplayId, CompletableFuture<Void>> running = new ConcurrentHashMap<>();
    /** The replays whose unfinished deletion was reported. */
    private final Set<ReplayId> reported = ConcurrentHashMap.newKeySet();

    /**
     * @param catalog the replay catalog
     * @param stores the stores of this server
     * @param local what this server keeps of replays
     * @param events publishes an event; it must not throw
     * @param clock dates the events
     */
    public ReplayRemoval(
            ReplayRepository catalog,
            ReplayStores stores,
            LocalReplays local,
            Consumer<ReplayEventPublisher.ReplayEvent> events,
            Clock clock) {
        this.catalog = Objects.requireNonNull(catalog, "catalog");
        this.stores = Objects.requireNonNull(stores, "stores");
        this.local = Objects.requireNonNull(local, "local");
        this.events = Objects.requireNonNull(events, "events");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Deletes an available or failed replay, or finishes its deletion. Blocks.
     *
     * @throws ReplayNotFoundException when the catalog does not know the replay
     * @throws ReplayStateException when the replay is still being recorded
     * @throws ReplayStorageException when its store cannot be reached; a replay whose deletion had
     *     not begun is unchanged then
     */
    public void remove(ReplayId replay) throws IOException {
        CompletableFuture<Void> own = new CompletableFuture<>();
        CompletableFuture<Void> other = running.putIfAbsent(replay, own);
        if (other != null) {
            Background.await(other);
            return;
        }
        try {
            removeNow(replay);
            own.complete(null);
        } catch (Throwable failure) {
            own.completeExceptionally(failure);
            throw failure;
        } finally {
            running.remove(replay, own);
        }
    }

    private void removeNow(ReplayId replay) {
        ReplayRepository.ReplayRow row =
                catalog.find(replay).orElseThrow(() -> new ReplayNotFoundException(replay));
        if (row.status() != RecordingStatus.AVAILABLE
                && row.status() != RecordingStatus.FAILED
                && row.status() != RecordingStatus.DELETING) {
            throw new ReplayStateException(replay, RecordingStatus.AVAILABLE);
        }
        // Found before anything changes, so a replay whose store is away stays as it is.
        Optional<ReplayStorage> storage = holding(row);
        if (row.status() != RecordingStatus.DELETING) {
            catalog.transition(deleting(replay, row.status()));
        }
        // First of all, so that nobody reads files that are about to go.
        local.drop(replay);
        storage.ifPresent(files -> delete(files, replay));
        try {
            catalog.delete(replay);
        } catch (ReplayNotFoundException finished) {
            // Another server got there first and has reported it.
            return;
        } finally {
            // What was opened or fetched while the files went.
            local.drop(replay);
        }
        events.accept(new ReplayEventPublisher.ReplayDeleted(replay, clock.instant()));
    }

    /** The storage with the replay's files; empty when none were ever written. */
    private Optional<ReplayStorage> holding(ReplayRepository.ReplayRow row) {
        if (row.store().isEmpty()) {
            return Optional.empty();
        }
        try {
            return Optional.of(stores.holding(row.replayId(), row.store().get()));
        } catch (IOException failure) {
            throw ReplayStorageException.storage(
                    "the store of replay " + row.replayId() + " could not be found", failure);
        }
    }

    private static void delete(ReplayStorage storage, ReplayId replay) {
        try {
            storage.delete(replay);
        } catch (IOException | RuntimeException failure) {
            throw ReplayStorageException.storage("the storage could not delete replay " + replay, failure);
        }
    }

    private static ReplayRepository.ReplayTransition deleting(ReplayId replay, RecordingStatus from) {
        return new ReplayRepository.ReplayTransition(
                replay, from, RecordingStatus.DELETING,
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
    }

    /** Finishes interrupted deletions and drops the data of deleted replays, now and repeatedly. */
    public void startPeriodic(Duration interval) {
        periodic.every("replay removal", Duration.ZERO, interval, this::upkeep);
    }

    /** One pass of the periodic work. */
    void upkeep() {
        finishInterrupted();
        local.sweep();
    }

    private void finishInterrupted() {
        Optional<String> cursor = Optional.empty();
        do {
            ReplayQuery.Builder query = ReplayQuery.builder().status(RecordingStatus.DELETING);
            cursor.ifPresent(query::cursor);
            ReplayPage<ReplayRepository.ReplayRow> page = catalog.page(query.build());
            page.items().forEach(row -> finish(row.replayId()));
            cursor = page.nextCursor();
        } while (cursor.isPresent());
    }

    private void finish(ReplayId replay) {
        if (running.containsKey(replay)) {
            return;
        }
        try {
            remove(replay);
            LOGGER.log(System.Logger.Level.INFO, "Finished the interrupted deletion of replay " + replay);
        } catch (ReplayNotFoundException finished) {
            // Another server got there first.
        } catch (IOException | RuntimeException failure) {
            if (reported.add(replay)) {
                LOGGER.log(System.Logger.Level.WARNING,
                        "the deletion of replay " + replay + " is not finished; it is tried again until its store"
                                + " can be reached: " + failure.getMessage());
            }
        }
    }

    /** Ends the periodic work. */
    @Override
    public void close() {
        periodic.close();
    }
}
