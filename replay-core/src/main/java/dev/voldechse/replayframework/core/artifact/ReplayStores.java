package dev.voldechse.replayframework.core.artifact;

import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.replay.IncompatibleReplayException;
import dev.voldechse.replayframework.api.replay.ReplayCompatibility;
import dev.voldechse.replayframework.storage.ReplayStorage;
import dev.voldechse.replayframework.storage.identity.StoreId;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * The stores configured on this server.
 *
 * <p>A store is known by the identity it carries itself. The names of the
 * configuration only select the store for new recordings and appear in
 * messages. Before a store is used for a replay it is asked for its identity,
 * so a directory that was emptied or a disk that is not mounted is never
 * mistaken for the store that was there before.</p>
 *
 * <p>Only an identity is a lasting answer. A store without one may get it from
 * another server at any time, so it is asked again before a replay is said to
 * lie elsewhere.</p>
 *
 * <p>Every method blocks and runs on a virtual thread.</p>
 */
public final class ReplayStores {
    private static final System.Logger LOGGER = System.getLogger(ReplayStores.class.getName());

    private final List<Store> stores;
    private final Store active;

    /**
     * @param stores the stores by their configured name
     * @param active the name of the store that receives new recordings
     */
    public ReplayStores(Map<String, ReplayStorage> stores, String active) {
        this.stores = Objects.requireNonNull(stores, "stores").entrySet().stream()
                .map(entry -> new Store(entry.getKey(), entry.getValue()))
                .toList();
        this.active = this.stores.stream().filter(store -> store.name.equals(active)).findFirst()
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
        for (Store store : likeliestFirst(identity)) {
            Optional<StoreId> carried;
            try {
                carried = store.ask();
            } catch (InterruptedIOException interrupted) {
                throw interrupted;
            } catch (IOException | RuntimeException failure) {
                if (unanswered == null) {
                    unanswered = new IOException("not every store could be asked for replay " + replayId);
                }
                unanswered.addSuppressed(new IOException("store " + store.name + " did not answer", failure));
                continue;
            }
            if (carried.filter(identity::equals).isPresent()) {
                requireUnique(store, identity);
                return store.storage;
            }
        }
        if (unanswered != null) {
            throw unanswered;
        }
        throw new IncompatibleReplayException(replayId, new ReplayCompatibility.StoreMissing(identity.toString()));
    }

    /**
     * Those of the identities that no store of this server has, for judging a
     * list. Asks only stores that were not in use yet, each once. As long as a
     * store has not answered, nothing counts as missing: a remote store that is
     * away neither slows the list down nor makes its replays disappear.
     */
    public Set<StoreId> missing(Set<StoreId> identities) {
        Set<StoreId> missing = new HashSet<>(identities);
        stores.forEach(store -> store.lastIdentity().ifPresent(missing::remove));
        if (missing.isEmpty()) {
            return Set.of();
        }
        for (Store store : stores) {
            if (store.lastIdentity().isPresent()) {
                continue;
            }
            if (store.answer.isEmpty()) {
                return Set.of();
            }
            try {
                store.ask().ifPresent(missing::remove);
            } catch (IOException | RuntimeException unanswered) {
                store.answer = Optional.empty();
                return Set.of();
            }
        }
        return Set.copyOf(missing);
    }

    /** Asks every store once and reports those that cannot be used. */
    public void survey() {
        for (Store store : stores) {
            try {
                Optional<StoreId> identity = store.ask();
                if (identity.isPresent()) {
                    requireUnique(store, identity.get());
                }
                LOGGER.log(System.Logger.Level.INFO, "Store {0}: {1}",
                        store.name, identity.map(StoreId::toString).orElse("not used yet"));
            } catch (IOException | RuntimeException failure) {
                LOGGER.log(System.Logger.Level.WARNING, "store " + store.name + " cannot be used now", failure);
            }
        }
    }

    /** Ends the use of every store; one that fails does not keep the others open. */
    public void close() throws IOException {
        IOException failure = null;
        for (Store store : stores) {
            try {
                store.storage.close();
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
    private List<Store> likeliestFirst(StoreId identity) {
        List<Store> ordered = new ArrayList<>(stores.size());
        stores.stream().filter(store -> store.lastCarried(identity)).forEach(ordered::add);
        stores.stream().filter(store -> !ordered.contains(store)).forEach(ordered::add);
        return ordered;
    }

    /** With a copy of a store beside it, a deleted replay would survive in the other one. */
    private void requireUnique(Store store, StoreId identity) throws IOException {
        for (Store other : stores) {
            if (other != store && other.lastCarried(identity)) {
                throw new IOException("stores " + store.name + " and " + other.name
                        + " both carry the identity " + identity + "; one is a copy of the other");
            }
        }
    }

    private static final class Store {
        private final String name;
        private final ReplayStorage storage;
        /** What the store answered last; empty as long as it never did. */
        private volatile Optional<Answer> answer = Optional.empty();

        private Store(String name, ReplayStorage storage) {
            this.name = Objects.requireNonNull(name, "name");
            this.storage = Objects.requireNonNull(storage, "storage");
        }

        private Optional<StoreId> ask() throws IOException {
            return answered(storage.identity());
        }

        private StoreId establish() throws IOException {
            return answered(Optional.of(storage.establishIdentity())).orElseThrow();
        }

        private Optional<StoreId> answered(Optional<StoreId> identity) {
            answer = Optional.of(new Answer(identity));
            return identity;
        }

        private Optional<StoreId> lastIdentity() {
            return answer.flatMap(Answer::identity);
        }

        private boolean lastCarried(StoreId identity) {
            return lastIdentity().filter(identity::equals).isPresent();
        }
    }

    /** What a store said about itself; a store that was never used carries no identity. */
    private record Answer(Optional<StoreId> identity) {
    }
}
