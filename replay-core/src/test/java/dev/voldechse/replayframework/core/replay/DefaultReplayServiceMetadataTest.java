package dev.voldechse.replayframework.core.replay;

import dev.voldechse.replayframework.core.TestPlugin;
import dev.voldechse.replayframework.core.marker.MarkerRegistry;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.AdapterDescriptor;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.metadata.QueryCapabilities;
import dev.voldechse.replayframework.api.metadata.ReplayMetadata;
import dev.voldechse.replayframework.api.metadata.ReplayMetadataKey;
import dev.voldechse.replayframework.api.query.ReplayPage;
import dev.voldechse.replayframework.api.query.ReplayQuery;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.api.replay.ReplayStorageBackend;
import dev.voldechse.replayframework.core.metadata.MetadataDecoder;
import dev.voldechse.replayframework.core.metadata.MetadataRegistry;
import dev.voldechse.replayframework.core.port.ReplayRepository;
import dev.voldechse.replayframework.storage.ArtifactKey;
import dev.voldechse.replayframework.storage.ByteRange;
import dev.voldechse.replayframework.storage.ReplayStorage;
import dev.voldechse.replayframework.storage.StagingReplay;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import net.kyori.adventure.key.Key;
import org.junit.jupiter.api.Test;

class DefaultReplayServiceMetadataTest {

    private static final ReplayMetadataKey<String> ARENA = ReplayMetadataKey.of(
            Key.key("example:arena"),
            String.class,
            QueryCapabilities.of(QueryCapabilities.Operation.EQUALITY));

    @Test
    void findAndQueryDecodeTypedValuesAndKeepUnknownKeys() {
        ReplayId replayId = ReplayId.random();
        Document values = Document.builder()
                .put("example:arena", "castle")
                .put("other:key", "kept")
                .build();
        MetadataRegistry registry = new MetadataRegistry(new MarkerRegistry());
        registry.register(TestPlugin.enabled(), ARENA);
        ReplayRepository repository = new StubRepository(row(replayId, values));
        DefaultReplayService service = new DefaultReplayService(
                repository,
                new NoopStorage(),
                () -> new AdapterDescriptor("paper-26_2", 782, 1, "0".repeat(64)),
                new MetadataDecoder(registry));

        ReplayMetadata found = service.find(replayId).toCompletableFuture().join().orElseThrow();
        ReplayMetadata queried = service.query(ReplayQuery.builder().build())
                .toCompletableFuture().join().items().getFirst();

        assertEquals("castle", found.value(ARENA).orElseThrow());
        assertEquals("castle", found.values().get(ARENA.key()));
        assertEquals("castle", queried.value(ARENA).orElseThrow());
        assertTrue(found.values().get(ARENA.key()) instanceof String);
        assertEquals(Optional.of("\"kept\""),
                found.unknown(Key.key("other:key")).map(value -> value.display()));
        assertEquals(Optional.of("\"kept\""),
                queried.unknown(Key.key("other:key")).map(value -> value.display()));
        assertTrue(found.unknownValues().containsKey(Key.key("other:key")));
    }

    private static ReplayRepository.ReplayRow row(ReplayId replayId, Document values) {
        Instant createdAt = Instant.parse("2026-12-15T10:00:00Z");
        return new ReplayRepository.ReplayRow(
                replayId,
                "Arena finale",
                "",
                RecordingStatus.AVAILABLE,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                "paper-26_2",
                782,
                1,
                1,
                ReplayStorageBackend.LOCAL,
                "replays/" + replayId,
                0L,
                0L,
                0L,
                0L,
                0L,
                Optional.empty(),
                createdAt,
                Optional.empty(),
                Optional.empty(),
                values,
                0L,
                1L);
    }

    private static final class StubRepository implements ReplayRepository {
        private final ReplayRow row;

        private StubRepository(ReplayRow row) {
            this.row = row;
        }

        @Override
        public CompletionStage<ReplayRow> create(ReplayCreate command) {
            throw new UnsupportedOperationException();
        }

        @Override
        public CompletionStage<Optional<ReplayRow>> find(ReplayId replayId) {
            return CompletableFuture.completedFuture(Optional.of(row));
        }

        @Override
        public CompletionStage<List<String>> metadataValues(Key key, int limit) {
            throw new UnsupportedOperationException();
        }

        @Override
        public CompletionStage<ReplayPage<ReplayRow>> page(ReplayQuery query) {
            return CompletableFuture.completedFuture(
                    new ReplayPage<>(List.of(row), Optional.empty()));
        }

        @Override
        public CompletionStage<ReplayRow> transition(ReplayTransition command) {
            throw new UnsupportedOperationException();
        }

        @Override
        public CompletionStage<Void> delete(ReplayId replayId) {
            throw new UnsupportedOperationException();
        }
    }

    private static final class NoopStorage implements ReplayStorage {
        @Override
        public CompletionStage<StagingReplay> stage(ReplayId replayId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public CompletionStage<Void> put(StagingReplay staging, ArtifactKey key, Path source) {
            throw new UnsupportedOperationException();
        }

        @Override
        public CompletionStage<Void> publish(StagingReplay staging) {
            throw new UnsupportedOperationException();
        }

        @Override
        public CompletionStage<Path> fetch(
                ReplayId replayId, ArtifactKey key, Optional<ByteRange> range, Path target) {
            throw new UnsupportedOperationException();
        }

        @Override
        public CompletionStage<Boolean> exists(ReplayId replayId, ArtifactKey key) {
            throw new UnsupportedOperationException();
        }

        @Override
        public CompletionStage<Void> delete(ReplayId replayId) {
            throw new UnsupportedOperationException();
        }
    }
}
