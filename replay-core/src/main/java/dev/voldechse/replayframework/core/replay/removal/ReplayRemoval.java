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
 * Deletes replays. The catalog row changes to {@code DELETING}. Then the cached data, the files and
 * finally the row are removed.
 *
 * <p>A deletion that was interrupted is continued by any server that reaches the store. Only {@link
 * #remove} starts a deletion.</p>
 */
public final class ReplayRemoval implements AutoCloseable {
    private static final System.Logger LOGGER = System.getLogger(ReplayRemoval.class.getName());

    private final ReplayRepository catalog;
    private final ReplayStores stores;
    private final LocalReplays local;
    private final Consumer<ReplayEventPublisher.ReplayEvent> events;
    private final Clock clock;
    private final Periodic periodic = new Periodic();
    /** The deletions that run on this server. A second caller waits for the first. */
    private final Map<ReplayId, CompletableFuture<Void>> running = new ConcurrentHashMap<>();
    /** The replays whose unfinished deletion was reported. */
    private final Set<ReplayId> reported = ConcurrentHashMap.newKeySet();

    /**
     * @param catalog the replay catalog
     * @param stores the stores of this server
     * @param local what this server keeps of replays
     * @param events publishes an event, it must not throw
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
     * @throws ReplayStorageException when its store cannot be reached, a replay whose deletion had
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
        // Determined first, so that nothing changes if the store cannot be reached.
        Optional<ReplayStorage> storage = holding(row);
        if (row.status() != RecordingStatus.DELETING) {
            catalog.transition(deleting(replay, row.status()));
        }
        // Done first, so that nothing reads the files that are being deleted.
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

    /** The storage with the files of the replay. Empty if no files were written. */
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
