package dev.voldechse.replayframework.core.artifact;

import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.storage.ArtifactKey;
import dev.voldechse.replayframework.storage.ByteRange;
import dev.voldechse.replayframework.storage.ReplayStorage;
import dev.voldechse.replayframework.storage.StagingReplay;
import dev.voldechse.replayframework.storage.identity.StoreId;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;

/** A storage that only knows its identity; a test overrides what it is about. */
public class FakeStorage implements ReplayStorage {

    private final StoreId identity;

    /** A store with an identity of its own. */
    public FakeStorage() {
        this(StoreId.random());
    }

    public FakeStorage(StoreId identity) {
        this.identity = identity;
    }

    /** The stores of a server that has only this one. */
    public static ReplayStores only(ReplayStorage storage) {
        return new ReplayStores(Map.of("main", storage), "main");
    }

    /** The identity, for a catalog row that names this store. */
    public final StoreId id() {
        return identity;
    }

    @Override
    public Optional<StoreId> identity() throws IOException {
        return Optional.of(identity);
    }

    @Override
    public StoreId establishIdentity() throws IOException {
        return identity().orElseThrow();
    }

    @Override
    public StagingReplay stage(ReplayId replayId) throws IOException {
        throw new UnsupportedOperationException();
    }

    @Override
    public void put(StagingReplay staging, ArtifactKey key, Path source) throws IOException {
        throw new UnsupportedOperationException();
    }

    @Override
    public void publish(StagingReplay staging) throws IOException {
        throw new UnsupportedOperationException();
    }

    @Override
    public Path fetch(ReplayId replayId, ArtifactKey key, Optional<ByteRange> range, Path target) throws IOException {
        throw new UnsupportedOperationException();
    }

    @Override
    public boolean exists(ReplayId replayId, ArtifactKey key) throws IOException {
        throw new UnsupportedOperationException();
    }

    @Override
    public void delete(ReplayId replayId) throws IOException {
        throw new UnsupportedOperationException();
    }
}
