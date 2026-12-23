package dev.voldechse.replayframework.database.postgresql.metadata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.node.StringNode;
import dev.voldechse.replayframework.api.failure.ReplayFailureCode;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.marker.Marker;
import dev.voldechse.replayframework.api.marker.ReplayMarkers;
import dev.voldechse.replayframework.api.metadata.MetadataMutation;
import dev.voldechse.replayframework.api.metadata.MetadataRevisionOperation;
import dev.voldechse.replayframework.api.metadata.QueryCapabilities;
import dev.voldechse.replayframework.api.metadata.ReplayMetadata;
import dev.voldechse.replayframework.api.metadata.ReplayMetadataKey;
import dev.voldechse.replayframework.api.query.MetadataPredicate;
import dev.voldechse.replayframework.api.query.ReplayQuery;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.api.replay.ReplayNotFoundException;
import dev.voldechse.replayframework.api.replay.ReplayStateException;
import dev.voldechse.replayframework.core.metadata.DefaultReplayMetadataService;
import dev.voldechse.replayframework.core.port.MetadataRepository.MetadataRevisionRow;
import dev.voldechse.replayframework.core.port.ReplayRepository.FailureDetails;
import dev.voldechse.replayframework.core.port.ReplayRepository.ReplayRow;
import dev.voldechse.replayframework.core.recording.publication.MetadataMarkerWriter;
import dev.voldechse.replayframework.database.postgresql.PersistenceTest;
import dev.voldechse.replayframework.database.postgresql.TestPlugin;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.concurrent.CompletionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import net.kyori.adventure.key.Key;
import org.junit.jupiter.api.Test;

/** The metadata of a replay and its history. */
class MetadataHistoryTest extends PersistenceTest {

    @Test
    void theHistoryKeepsWhatWasRecordedAndComesInPages() {
        ReplayId id = create("Round 7", Document.empty());
        assertEquals(List.of("0 Round 7"), states(history(id, OptionalLong.empty(), 10)));
        change(MetadataMutation.builder(id).expectedRevision(0L).title("Final"));
        change(MetadataMutation.builder(id).expectedRevision(1L).put(ARENA, "castle"));
        change(MetadataMutation.builder(id).expectedRevision(2L).remove(ARENA.key()));

        List<MetadataRevisionRow> newest = history(id, OptionalLong.empty(), 2);
        assertEquals(List.of("3 Final", "2 Final"), states(newest));
        assertEquals(List.of(MetadataRevisionOperation.REMOVE, MetadataRevisionOperation.SET),
                newest.stream().map(MetadataRevisionRow::operation).toList());
        assertEquals(Optional.of(StringNode.of("castle")), newest.getLast().snapshot().values().node("example:arena"));
        List<MetadataRevisionRow> rest = history(id, OptionalLong.of(2L), 10);
        assertEquals(List.of("1 Final", "0 Round 7"), states(rest));
        assertEquals(MetadataRevisionOperation.RECORDED, rest.getLast().operation());
        assertEquals(CREATED, rest.getLast().timestamp());
        assertEquals(List.of(), history(id, OptionalLong.of(0L), 10));
        assertThrows(ReplayNotFoundException.class,
                () -> history(ReplayId.random(), OptionalLong.empty(), 10));
    }

    @Test
    void aChangeForAnotherRevisionIsRefused() {
        ReplayId id = create("Round 7", Document.empty());
        change(MetadataMutation.builder(id).expectedRevision(0L).title("Final"));

        assertThrows(CompletionException.class,
                () -> change(MetadataMutation.builder(id).expectedRevision(0L).title("Late")));
        assertEquals("Final", metadata.current(id).orElseThrow().title());
        assertEquals(Optional.empty(), metadata.current(ReplayId.random()));
    }

    @Test
    void keepsValuesNobodyRegistered() {
        ReplayId id = create("Unknown", Document.of("other:key", StringNode.of("kept")));

        ReplayMetadata changed = change(MetadataMutation.builder(id).expectedRevision(0L).put(ARENA, "castle"));

        assertEquals(Optional.of("castle"), changed.value(ARENA));
        assertTrue(changed.unknown(Key.key("other:key")).isPresent());
    }

    @Test
    void whatTheRecordingWritesIsNoRevisionAndEndsWithIt() {
        ReplayId id = create("Marked", Document.empty());
        MetadataMarkerWriter writer = new MetadataMarkerWriter(metadata);
        List<Marker> markers = new ArrayList<>();
        for (int second = 0; second < 50; second++) {
            markers.add(kill(second));
            writer.write(id, List.copyOf(markers));
        }
        assertEquals(50, current(id).value(ReplayMarkers.KEY).orElseThrow().size());
        assertEquals(1, history(id, OptionalLong.empty(), 10).size());

        fail(id, RecordingStatus.INITIALIZING,
                new FailureDetails(ReplayFailureCode.STORAGE_ERROR, "disk full", CREATED.plusSeconds(99)));
        assertThrows(ReplayStateException.class, () -> writer.write(id, List.of(kill(99))));
    }

    @Test
    void theRecordingAndAPersonWriteAtTheSameTimeAndLoseNothing() throws Exception {
        ReplayId id = create("Busy", Document.empty());
        MetadataMarkerWriter writer = new MetadataMarkerWriter(metadata);
        FutureTask<Void> recording = new FutureTask<>(() -> {
            for (int second = 0; second < 40; second++) {
                writer.write(id, List.of(kill(second)));
            }
            return null;
        });
        Thread.startVirtualThread(recording);
        for (long revision = 0; revision < 40; revision++) {
            change(MetadataMutation.builder(id).expectedRevision(revision).title("Title " + revision));
        }
        recording.get(30, TimeUnit.SECONDS);

        assertEquals("Title 39", current(id).title());
        assertEquals(40L, current(id).revision());
        assertEquals(40, current(id).value(ReplayMarkers.KEY).orElseThrow().size());
    }

    record Kill(String killer, String victim, Duration at) {
    }

    record Round(Integer number, List<Kill> kills) {
    }

    record Match(String mode, List<Round> rounds, Map<String, Integer> scores) {
    }

    @Test
    void storesTreesAndFindsThemByAPartOfThem() {
        ReplayMetadataKey<Match> match = ReplayMetadataKey.of(Key.key("example:match"), Match.class,
                QueryCapabilities.of(QueryCapabilities.Operation.CONTAINMENT));
        registry.register(TestPlugin.enabled(), match);
        ReplayId id = create("Tree", Document.empty());
        Match played = new Match("duel", List.of(
                new Round(1, List.of(new Kill("alex", "sam", Duration.ofSeconds(12)))),
                new Round(2, List.of(new Kill("sam", "kim", Duration.ofSeconds(31))))), Map.of("alex", 1, "sam", 2));
        change(MetadataMutation.builder(id).expectedRevision(0L).put(match, played));

        assertEquals(played, current(id).value(match).orElseThrow());
        assertEquals(List.of(id), with(match, kill("sam", "kim")));
        assertEquals(List.of(), with(match, kill("kim", "sam")));
    }

    private static Match kill(String killer, String victim) {
        return new Match(null, List.of(new Round(null, List.of(new Kill(killer, victim, null)))), null);
    }

    private <T> List<ReplayId> with(ReplayMetadataKey<T> key, T part) {
        return replays.page(ReplayQuery.builder().where(key, MetadataPredicate.contains(part)).build())
                .items().stream().map(ReplayRow::replayId).toList();
    }

    private DefaultReplayMetadataService service() {
        return new DefaultReplayMetadataService(metadata, registry, Runnable::run);
    }

    private ReplayMetadata current(ReplayId id) {
        return service().get(id).toCompletableFuture().join();
    }

    private ReplayMetadata change(MetadataMutation.Builder mutation) {
        return service().apply(mutation.build()).toCompletableFuture().join();
    }

    private List<MetadataRevisionRow> history(ReplayId id, OptionalLong before, int limit) {
        return metadata.history(id, before, limit);
    }

    private static List<String> states(List<MetadataRevisionRow> rows) {
        return rows.stream().map(row -> row.revision() + " " + row.snapshot().title()).toList();
    }

    private static Marker kill(int second) {
        return new Marker(Duration.ofSeconds(second), Key.key("example:kill"), Document.empty(), Optional.empty());
    }
}
