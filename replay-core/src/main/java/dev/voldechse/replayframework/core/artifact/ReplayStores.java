package dev.voldechse.replayframework.core.artifact;

import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.replay.IncompatibleReplayException;
import dev.voldechse.replayframework.api.replay.ReplayCompatibility;
import dev.voldechse.replayframework.storage.ReplayStorage;
import dev.voldechse.replayframework.storage.identity.StoreId;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.LongSupplier;
import java.util.stream.Stream;

/**
 * The stores configured on this server.
 *
 * <p>A store is known by the identity it carries itself. The names of the
 * configuration only select the store for new recordings and appear in
 * messages. Before a store is used for a replay it is asked for its identity,
 * so a directory that was emptied or a disk that is not mounted is never
 * mistaken for the store that was there before.</p>
 *
 * <p>Every method blocks and runs on a virtual thread.</p>
 */
public final class ReplayStores {
    private static final System.Logger LOGGER = System.getLogger(ReplayStores.class.getName());
    /**
     * How long a list waits for the answers of the stores. A connection to a server that does not
     * answer fails much later.
     */
    private static final Duration LIST_PATIENCE = Duration.ofSeconds(1);

    private final List<StoreContact> stores;
    private final StoreContact active;

    /**
     * @param stores the stores by their configured name
     * @param active the name of the store that receives new recordings
     */
    public ReplayStores(Map<String, ReplayStorage> stores, String active) {
        this(stores, active, System::nanoTime);
    }

    /** Creates the stores with a clock that decides how old an answer is. */
    ReplayStores(Map<String, ReplayStorage> stores, String active, LongSupplier nanoTime) {
        this.stores = Objects.requireNonNull(stores, "stores").entrySet().stream()
                .map(entry -> new StoreContact(entry.getKey(), entry.getValue(), nanoTime))
                .toList();
        this.active = this.stores.stream().filter(store -> store.name().equals(active)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("no store is named " + active));
    }

    /**
     * The identity of the store that receives new recordings. A store that was
     * never used gets its identity here.
     */
    public StoreId active() throws IOException {
        StoreId identity = active.establish();
        requireUnique(active, identity);
        return identity;
    }

    /**
     * The storage of the store that holds a replay.
     *
     * @param replayId the replay, for the failure
     * @param identity the store the catalog names for it
     * @throws IncompatibleReplayException when no store of this server has the identity
     * @throws IOException when it is not known, because a store could not be asked
     */
    public ReplayStorage holding(ReplayId replayId, StoreId identity) throws IOException {
        Objects.requireNonNull(replayId, "replayId");
        Objects.requireNonNull(identity, "identity");
        IOException unanswered = null;
        for (StoreContact store : likeliestFirst(identity)) {
            Optional<StoreId> carried;
            try {
                carried = store.ask();
            } catch (InterruptedIOException interrupted) {
                throw interrupted;
            } catch (IOException | RuntimeException failure) {
                if (unanswered == null) {
                    unanswered = new IOException("not every store could be asked for replay " + replayId);
                }
                unanswered.addSuppressed(new IOException("store " + store.name() + " did not answer", failure));
                continue;
            }
            if (carried.filter(identity::equals).isPresent()) {
                requireUnique(store, identity);
                return store.storage();
            }
        }
        if (unanswered != null) {
            throw unanswered;
        }
        throw new IncompatibleReplayException(replayId, new ReplayCompatibility.StoreMissing(identity.toString()));
    }

    /**
     * Where the stores are that hold the replays of a list. An answer that is a
     * few seconds old is good enough to say that a store is here. Before one is
     * said to be missing, every store is asked now, for another server may have
     * used it first a moment ago. The stores are asked all at once and waited
     * for only briefly: one that is late is judged by what it said before, and
     * its answer serves the next list.
     *
     * @param identities the stores the catalog names
     * @return the whereabouts of each
     */
    public Map<StoreId, Whereabouts> locate(Set<StoreId> identities) {
        long deadline = System.nanoTime() + LIST_PATIENCE.toNanos();
        // A store that is away must not delay a list that has no replay in it.
        await(stores.stream().filter(store -> identities.stream().anyMatch(store::carried))
                .map(StoreContact::recent), deadline);
        if (!identities.stream().allMatch(this::isHere)) {
            await(stores.stream().map(StoreContact::current), deadline);
        }
        Map<StoreId, Whereabouts> found = new HashMap<>();
        for (StoreId identity : identities) {
            found.put(identity, isHere(identity) ? Whereabouts.HERE
                    : stores.stream().allMatch(StoreContact::reachable) ? Whereabouts.MISSING
                    : Whereabouts.UNREACHABLE);
        }
        return Map.copyOf(found);
    }

    private boolean isHere(StoreId identity) {
        return stores.stream().anyMatch(store -> store.holds(identity));
    }

    private static void await(Stream<CompletableFuture<StoreContact.Answer>> answers, long deadline) {
        try {
            CompletableFuture.allOf(answers.toArray(CompletableFuture[]::new))
                    .get(Math.max(0L, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
        } catch (TimeoutException late) {
            // Uses the previous answer. The question is still running.
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException impossible) {
            throw new IllegalStateException("a failure is an answer", impossible);
        }
    }

    /** Asks every store after the start and reports what it said, however long that takes. */
    public void survey() {
        Map<StoreContact, CompletableFuture<StoreContact.Answer>> answers = new HashMap<>();
        stores.forEach(store -> answers.put(store, store.recent()));
        for (StoreContact store : stores) {
            StoreContact.Answer answer = answers.get(store).join();
            if (answer.failure().isPresent()) {
                LOGGER.log(System.Logger.Level.WARNING,
                        "store " + store.name() + " cannot be used now", answer.failure().get());
                continue;
            }
            LOGGER.log(System.Logger.Level.INFO, "Store {0}: {1}",
                    store.name(), answer.identity().map(StoreId::toString).orElse("not used yet"));
            try {
                if (answer.identity().isPresent()) {
                    requireUnique(store, answer.identity().get());
                }
            } catch (IOException copy) {
                LOGGER.log(System.Logger.Level.WARNING, copy.getMessage());
            }
        }
    }

    /** Ends the use of every store. One that fails does not keep the others open. */
    public void close() throws IOException {
        IOException failure = null;
        for (StoreContact store : stores) {
            try {
                store.close();
            } catch (IOException | RuntimeException failed) {
                if (failure == null) {
                    failure = new IOException("not every store could be closed");
                }
                failure.addSuppressed(failed);
            }
        }
        if (failure != null) {
            throw failure;
        }
    }

    /** The store that had the identity when it was last asked comes first, so usually only one is asked. */
    private List<StoreContact> likeliestFirst(StoreId identity) {
        List<StoreContact> ordered = new ArrayList<>(stores.size());
        stores.stream().filter(store -> store.carried(identity)).forEach(ordered::add);
        stores.stream().filter(store -> !ordered.contains(store)).forEach(ordered::add);
        return ordered;
    }

    /** With a copy of a store beside it, a deleted replay would survive in the other one. */
    private void requireUnique(StoreContact store, StoreId identity) throws IOException {
        for (StoreContact other : stores) {
            if (other != store && other.carried(identity)) {
                throw new IOException("stores " + store.name() + " and " + other.name()
                        + " both carry the identity " + identity + "; one is a copy of the other");
            }
        }
    }

    /** Where the store of a replay is, seen from this server. */
    public enum Whereabouts {
        /** One of the stores of this server, and it answers. */
        HERE,
        /** No store that answers has it, but not every store answers. */
        UNREACHABLE,
        /** Every store of this server answers, and none has it. */
        MISSING
    }
}
