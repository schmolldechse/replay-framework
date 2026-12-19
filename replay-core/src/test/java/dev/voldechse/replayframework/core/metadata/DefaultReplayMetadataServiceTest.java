package dev.voldechse.replayframework.core.metadata;

import dev.voldechse.replayframework.core.TestPlugin;
import dev.voldechse.replayframework.core.marker.MarkerRegistry;
import dev.voldechse.replayframework.api.metadata.MetadataConflictException;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.node.StringNode;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.metadata.MetadataMutation;
import dev.voldechse.replayframework.api.metadata.MetadataRevisionOperation;
import dev.voldechse.replayframework.api.metadata.QueryCapabilities;
import dev.voldechse.replayframework.api.metadata.ReplayMetadata;
import dev.voldechse.replayframework.api.metadata.ReplayMetadataKey;
import dev.voldechse.replayframework.core.port.MetadataRepository;
import net.kyori.adventure.key.Key;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DefaultReplayMetadataServiceTest {

    private static final ReplayMetadataKey<String> ARENA_KEY = ReplayMetadataKey.of(
            Key.key("example:arena"),
            String.class,
            QueryCapabilities.of(
                    QueryCapabilities.Operation.EQUALITY,
                    new QueryCapabilities.Operation[]{QueryCapabilities.Operation.EXISTENCE}));

    @Test
    void decodesRegisteredJsonValuesIntoTypedMetadata() {
        ReplayId replayId = ReplayId.random();
        Document values = Document.builder().put("example:arena", "castle").build();
        InMemoryMetadataRepository repository = new InMemoryMetadataRepository(
                new MetadataRepository.MetadataSnapshot(
                        replayId, "Replay", "Description", 0L, values));
        DefaultReplayMetadataService service = service(repository);

        ReplayMetadata metadata = service.get(replayId).toCompletableFuture().join();

        assertEquals("castle", metadata.value(ARENA_KEY).orElseThrow());
        assertEquals(0L, metadata.revision());
    }

    @Test
    void appliesTypedMutationAsNextRevisionWithCompletePortSnapshot() {
        ReplayId replayId = ReplayId.random();
        InMemoryMetadataRepository repository = new InMemoryMetadataRepository(
                new MetadataRepository.MetadataSnapshot(
                        replayId, "Replay", "Description", 0L, Document.empty()));
        DefaultReplayMetadataService service = service(repository);

        ReplayMetadata result = service.apply(MetadataMutation.builder(replayId)
                .expectedRevision(0L)
                .put(ARENA_KEY, "castle")
                .build()).toCompletableFuture().join();

        assertEquals(1L, result.revision());
        assertEquals("castle", result.value(ARENA_KEY).orElseThrow());
        assertEquals(1L, repository.lastWrite.nextSnapshot().revision());
        assertEquals(MetadataRevisionOperation.SET, repository.lastWrite.operation());
        assertEquals(Optional.of(StringNode.of("castle")), repository.lastWrite.nextSnapshot().values()
                .node("example:arena"));
    }

    @Test
    void keepsUnknownKeysReadableAndPreservesThemAcrossAPatch() {
        ReplayId replayId = ReplayId.random();
        Document values = Document.builder()
                .put("example:arena", "castle")
                .put("other:key", "kept")
                .build();
        InMemoryMetadataRepository repository = new InMemoryMetadataRepository(
                new MetadataRepository.MetadataSnapshot(
                        replayId, "Replay", "Description", 0L, values));
        DefaultReplayMetadataService service = service(repository);

        ReplayMetadata read = service.get(replayId).toCompletableFuture().join();

        assertEquals("castle", read.value(ARENA_KEY).orElseThrow());
        assertEquals(Optional.of("\"kept\""),
                read.unknown(Key.key("other:key")).map(value -> value.display()));

        ReplayMetadata written = service.apply(MetadataMutation.builder(replayId)
                .expectedRevision(0L)
                .title("Renamed")
                .build()).toCompletableFuture().join();

        assertEquals("Renamed", written.title());
        assertEquals("castle", written.value(ARENA_KEY).orElseThrow());
        assertEquals(Optional.of("\"kept\""),
                written.unknown(Key.key("other:key")).map(value -> value.display()));
        assertEquals(Optional.of(StringNode.of("kept")),
                repository.lastWrite.nextSnapshot().values().node("other:key"));
    }

    @Test
    void removesAnUnknownKeyWithoutARegistration() {
        ReplayId replayId = ReplayId.random();
        Document values = Document.builder()
                .put("example:arena", "castle")
                .put("other:key", "kept")
                .build();
        InMemoryMetadataRepository repository = new InMemoryMetadataRepository(
                new MetadataRepository.MetadataSnapshot(
                        replayId, "Replay", "Description", 0L, values));
        DefaultReplayMetadataService service = service(repository);

        ReplayMetadata removed = service.apply(MetadataMutation.builder(replayId)
                .expectedRevision(0L)
                .remove(Key.key("other:key"))
                .build()).toCompletableFuture().join();

        assertTrue(removed.unknownKeys().isEmpty());
        assertEquals("castle", removed.value(ARENA_KEY).orElseThrow());
        assertTrue(removed.unknown(Key.key("other:key")).isEmpty());
    }

    @Test
    void rejectsRawValuesForRegisteredKeys() {
        ReplayId replayId = ReplayId.random();
        InMemoryMetadataRepository repository = new InMemoryMetadataRepository(
                new MetadataRepository.MetadataSnapshot(
                        replayId, "Replay", "Description", 0L, Document.empty()));
        DefaultReplayMetadataService service = service(repository);

        CompletionException failure = assertThrows(CompletionException.class,
                () -> service.apply(MetadataMutation.builder(replayId)
                        .expectedRevision(0L)
                        .putRaw(ARENA_KEY.key(), StringNode.of("bypass"))
                        .build()).toCompletableFuture().join());

        assertTrue(failure.getCause().getMessage().contains("registered"),
                failure.getCause().getMessage());
        assertEquals(0, repository.applyCount);
    }

    @Test
    void rejectsStaleMutationBeforeRepositoryApply() {
        ReplayId replayId = ReplayId.random();
        InMemoryMetadataRepository repository = new InMemoryMetadataRepository(
                new MetadataRepository.MetadataSnapshot(
                        replayId, "Replay", "Description", 2L, Document.empty()));
        DefaultReplayMetadataService service = service(repository);

        CompletionException exception = assertThrows(
                CompletionException.class,
                () -> service.apply(MetadataMutation.builder(replayId)
                        .expectedRevision(1L)
                        .description("stale")
                        .build())
                        .toCompletableFuture()
                        .join());

        assertInstanceOf(
                MetadataConflictException.class,
                exception.getCause());
        assertEquals(0, repository.applyCount);
    }

    private static DefaultReplayMetadataService service(InMemoryMetadataRepository repository) {
        MetadataRegistry registry = new MetadataRegistry(new MarkerRegistry());
        registry.register(TestPlugin.enabled(), ARENA_KEY);
        return new DefaultReplayMetadataService(repository, registry);
    }

    private static final class InMemoryMetadataRepository implements MetadataRepository {
        private MetadataSnapshot current;
        private final List<MetadataRevisionRow> revisions = new ArrayList<>();
        private MetadataWrite lastWrite;
        private int applyCount;

        private InMemoryMetadataRepository(MetadataSnapshot current) {
            this.current = current;
        }

        @Override
        public CompletableFuture<Optional<MetadataSnapshot>> current(ReplayId replayId) {
            return CompletableFuture.completedFuture(
                    current.replayId().equals(replayId) ? Optional.of(current) : Optional.empty());
        }

        @Override
        public CompletableFuture<List<MetadataRevisionRow>> history(ReplayId replayId) {
            return CompletableFuture.completedFuture(List.copyOf(revisions));
        }

        @Override
        public CompletableFuture<MetadataSnapshot> apply(MetadataWrite command) {
            applyCount++;
            lastWrite = command;
            current = command.nextSnapshot();
            revisions.add(new MetadataRevisionRow(
                    command.nextSnapshot().revision(),
                    command.committedAt(),
                    command.operation(),
                    command.nextSnapshot()));
            return CompletableFuture.completedFuture(current);
        }
    }
}
