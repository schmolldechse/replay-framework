package dev.voldechse.replayframework.runtime.storage;

import dev.voldechse.replayframework.api.document.Field;
import dev.voldechse.replayframework.api.document.codec.Codecs;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.schema.Schema;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.storage.ArtifactKey;
import dev.voldechse.replayframework.storage.ByteRange;
import dev.voldechse.replayframework.storage.ReplayStorage;
import dev.voldechse.replayframework.storage.StagingReplay;
import dev.voldechse.replayframework.storage.identity.StoreId;
import dev.voldechse.replayframework.storage.provider.StorageProvider;
import java.nio.file.Path;
import java.util.Optional;

/** A kind of store the runtime does not know: it is there through its service file alone. */
public final class MemoryStorageProvider implements StorageProvider {

    private static final Field<String> LABEL = Codecs.STRING.field("label");

    @Override
    public String type() {
        return "memory";
    }

    @Override
    public Schema settings() {
        return Schema.builder().strict().field(LABEL).build();
    }

    @Override
    public ReplayStorage open(Document settings, Path dataDirectory) {
        if (settings.require(LABEL).isBlank()) {
            throw new IllegalArgumentException("label must not be blank");
        }
        return new MemoryStorage();
    }

    /** Remembers its identity and whether it was closed. */
    static final class MemoryStorage implements ReplayStorage {
        private final StoreId identity = StoreId.random();
        boolean closed;

        @Override
        public Optional<StoreId> identity() {
            return Optional.of(identity);
        }

        @Override
        public StoreId establishIdentity() {
            return identity;
        }

        @Override
        public StagingReplay stage(ReplayId replayId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void put(StagingReplay staging, ArtifactKey key, Path source) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void publish(StagingReplay staging) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Path fetch(ReplayId replayId, ArtifactKey key, Optional<ByteRange> range, Path target) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean exists(ReplayId replayId, ArtifactKey key) {
            return false;
        }

        @Override
        public void delete(ReplayId replayId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void close() {
            closed = true;
        }
    }
}
