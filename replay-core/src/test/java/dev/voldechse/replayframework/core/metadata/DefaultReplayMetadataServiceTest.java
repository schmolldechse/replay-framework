package dev.voldechse.replayframework.core.metadata;

import dev.voldechse.replayframework.core.TestPlugin;
import dev.voldechse.replayframework.core.marker.MarkerRegistry;
import dev.voldechse.replayframework.api.metadata.MetadataConflictException;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.node.StringNode;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.metadata.MetadataMutation;
import dev.voldechse.replayframework.api.metadata.QueryCapabilities;
import dev.voldechse.replayframework.api.metadata.ReplayMetadata;
import dev.voldechse.replayframework.api.metadata.ReplayMetadataKey;
import dev.voldechse.replayframework.core.port.TestMetadata;
import net.kyori.adventure.key.Key;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;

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
        TestMetadata repository = new TestMetadata(replayId, "Replay", values);
        DefaultReplayMetadataService service = service(repository);

        ReplayMetadata metadata = service.get(replayId).toCompletableFuture().join();

        assertEquals("castle", metadata.value(ARENA_KEY).orElseThrow());
        assertEquals(0L, metadata.revision());
    }

    @Test
    void appliesTypedMutationAsNextRevisionWithCompletePortSnapshot() {
        ReplayId replayId = ReplayId.random();
        TestMetadata repository = new TestMetadata(replayId, "Replay", Document.empty());
        DefaultReplayMetadataService service = service(repository);

        ReplayMetadata result = service.apply(MetadataMutation.builder(replayId)
                .expectedRevision(0L)
                .put(ARENA_KEY, "castle")
                .build()).toCompletableFuture().join();

        assertEquals(1L, result.revision());
        assertEquals("castle", result.value(ARENA_KEY).orElseThrow());
        assertEquals(1L, repository.current().revision());
        assertEquals(Optional.of(StringNode.of("castle")), repository.current().values().node("example:arena"));
    }

    @Test
    void keepsUnknownKeysReadableAndPreservesThemAcrossAPatch() {
        ReplayId replayId = ReplayId.random();
        Document values = Document.builder()
                .put("example:arena", "castle")
                .put("other:key", "kept")
                .build();
        TestMetadata repository = new TestMetadata(replayId, "Replay", values);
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
                repository.current().values().node("other:key"));
    }

    @Test
    void removesAnUnknownKeyWithoutARegistration() {
        ReplayId replayId = ReplayId.random();
        Document values = Document.builder()
                .put("example:arena", "castle")
                .put("other:key", "kept")
                .build();
        TestMetadata repository = new TestMetadata(replayId, "Replay", values);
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
        TestMetadata repository = new TestMetadata(replayId, "Replay", Document.empty());
        DefaultReplayMetadataService service = service(repository);

        CompletionException failure = assertThrows(CompletionException.class,
                () -> service.apply(MetadataMutation.builder(replayId)
                        .expectedRevision(0L)
                        .putRaw(ARENA_KEY.key(), StringNode.of("bypass"))
                        .build()).toCompletableFuture().join());

        assertTrue(failure.getCause().getMessage().contains("registered"),
                failure.getCause().getMessage());
        assertEquals(0L, repository.current().revision());
    }

    @Test
    void aStaleMutationChangesNothing() {
        ReplayId replayId = ReplayId.random();
        TestMetadata repository = new TestMetadata(replayId, "Replay", Document.empty());
        DefaultReplayMetadataService service = service(repository);
        join(service.apply(MetadataMutation.builder(replayId).expectedRevision(0L).title("First").build()));

        CompletionException exception = assertThrows(CompletionException.class, () -> join(service.apply(
                MetadataMutation.builder(replayId).expectedRevision(0L).description("stale").build())));

        assertInstanceOf(MetadataConflictException.class, exception.getCause());
        assertEquals(1L, repository.current().revision());
        assertEquals("", repository.current().description());
    }

    @Test
    void theHistoryBeginsWithWhatWasRecordedAndEndsWithTheCurrentState() {
        ReplayId replayId = ReplayId.random();
        TestMetadata repository =
                new TestMetadata(replayId, "Round 7", Document.builder().put("example:arena", "castle").build());
        DefaultReplayMetadataService service = service(repository);

        assertEquals(List.of("0 RECORDED Round 7 castle"), history(service, replayId));

        join(service.apply(MetadataMutation.builder(replayId).expectedRevision(0L).title("Final").build()));
        join(service.apply(MetadataMutation.builder(replayId).expectedRevision(1L).remove(ARENA_KEY.key()).build()));

        assertEquals(
                List.of("0 RECORDED Round 7 castle", "1 SET Final castle", "2 REMOVE Final -"),
                history(service, replayId));
    }

    @Test
    void aMutationThatChangesNothingMakesNoRevision() {
        ReplayId replayId = ReplayId.random();
        TestMetadata repository = new TestMetadata(replayId, "Replay", Document.empty());
        DefaultReplayMetadataService service = service(repository);

        ReplayMetadata same = join(service.apply(
                MetadataMutation.builder(replayId).expectedRevision(0L).title("Replay").build()));

        assertEquals(0L, same.revision());
        assertEquals(1, history(service, replayId).size());
    }

    @Test
    void whatTheRecordingWritesMeanwhileSurvivesAMutationReadBefore() {
        ReplayId replayId = ReplayId.random();
        TestMetadata repository = new TestMetadata(replayId, "Replay", Document.empty());
        DefaultReplayMetadataService service = service(repository);
        ReplayMetadata read = join(service.get(replayId));
        repository.record(replayId, values -> values.with("replay:other", StringNode.of("recorded")));

        ReplayMetadata written = join(service.apply(
                MetadataMutation.builder(replayId).expectedRevision(read.revision()).title("Named").build()));

        assertEquals("Named", written.title());
        assertEquals(Optional.of("\"recorded\""),
                written.unknown(Key.key("replay:other")).map(value -> value.display()));
    }

    private static List<String> history(DefaultReplayMetadataService service, ReplayId replayId) {
        return join(service.history(replayId)).stream()
                .map(revision -> revision.revision() + " " + revision.operation() + " "
                        + revision.snapshot().title() + " " + revision.snapshot().value(ARENA_KEY).orElse("-"))
                .toList();
    }

    private static <T> T join(CompletionStage<T> stage) {
        return stage.toCompletableFuture().join();
    }

    private static DefaultReplayMetadataService service(TestMetadata repository) {
        MetadataRegistry registry = new MetadataRegistry(new MarkerRegistry());
        registry.register(TestPlugin.enabled(), ARENA_KEY);
        return new DefaultReplayMetadataService(repository, registry, Runnable::run);
    }
}
