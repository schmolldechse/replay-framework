package dev.voldechse.replayframework.core.metadata;

import com.google.gson.Gson;
import dev.voldechse.replayframework.api.document.Codec;
import dev.voldechse.replayframework.api.document.codec.UnionCodec;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.node.Node;
import dev.voldechse.replayframework.api.document.codec.reflect.RecordCodec;
import dev.voldechse.replayframework.api.document.format.json.JsonFormat;
import dev.voldechse.replayframework.api.document.type.ValueType;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.metadata.MetadataMutation;
import dev.voldechse.replayframework.api.metadata.MetadataRevision;
import dev.voldechse.replayframework.api.metadata.QueryCapabilities;
import dev.voldechse.replayframework.api.metadata.ReplayMetadata;
import dev.voldechse.replayframework.api.metadata.ReplayMetadataKey;
import dev.voldechse.replayframework.core.port.MetadataRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import net.kyori.adventure.key.Key;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Metadata whose values are whole trees: nested records, generic collections,
 * recursive records and sealed variants, through the real service.
 */
class TreeMetadataTest {

    enum Side { RED, BLUE }

    record Kill(UUID killer, UUID victim, Optional<String> weapon, Duration at) {
    }

    record Round(int number, Side winner, Duration length, List<Kill> kills) {
    }

    record Team(String name, Set<UUID> members) {
    }

    record MatchSummary(
            String mode,
            Instant startedAt,
            Map<Side, Team> teams,
            List<Round> rounds,
            Map<UUID, Integer> scores,
            Optional<Duration> overtime) {
    }

    /** A real tree: a tournament bracket of any depth. */
    record Bracket(String team, List<Bracket> children) {
    }

    sealed interface Highlight permits Clutch, Ace {
    }

    record Clutch(UUID player, int against) implements Highlight {
    }

    record Ace(UUID player, int round) implements Highlight {
    }

    /** What an older plugin stored through Gson's reflection. */
    record LegacyStats(String map, int kills, List<String> mvps, Map<String, Double> accuracy) {
    }

    private static final QueryCapabilities CONTAINS = QueryCapabilities.of(
            QueryCapabilities.Operation.CONTAINMENT,
            new QueryCapabilities.Operation[]{QueryCapabilities.Operation.EXISTENCE});

    static final ReplayMetadataKey<MatchSummary> SUMMARY =
            ReplayMetadataKey.of(Key.key("arena:summary"), MatchSummary.class, CONTAINS);
    static final ReplayMetadataKey<List<Round>> ROUNDS =
            ReplayMetadataKey.of(Key.key("arena:rounds"), new ValueType<List<Round>>() {}, CONTAINS);
    static final ReplayMetadataKey<Map<UUID, List<Kill>>> KILLS_BY_PLAYER =
            ReplayMetadataKey.of(Key.key("arena:kills"), new ValueType<Map<UUID, List<Kill>>>() {}, CONTAINS);
    static final ReplayMetadataKey<Bracket> BRACKET =
            ReplayMetadataKey.of(Key.key("arena:bracket"), Bracket.class, CONTAINS);
    static final ReplayMetadataKey<List<Highlight>> HIGHLIGHTS = ReplayMetadataKey.of(
            Key.key("arena:highlights"),
            new ValueType<List<Highlight>>() {},
            UnionCodec.builder(Highlight.class)
                    .variant("clutch", Clutch.class, RecordCodec.of(Clutch.class))
                    .variant("ace", Ace.class, RecordCodec.of(Ace.class))
                    .build()
                    .listOf(),
            CONTAINS);
    static final ReplayMetadataKey<LegacyStats> LEGACY =
            ReplayMetadataKey.of(Key.key("arena:legacy"), LegacyStats.class, CONTAINS);

    private static final UUID ALEX = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID SAM = UUID.fromString("00000000-0000-0000-0000-00000000000b");

    private static Round round(int number) {
        return new Round(number, Side.RED, Duration.ofSeconds(95),
                List.of(new Kill(ALEX, SAM, Optional.of("bow"), Duration.ofSeconds(40)),
                        new Kill(SAM, ALEX, Optional.empty(), Duration.ofSeconds(80))));
    }

    private static MatchSummary summary() {
        Map<Side, Team> teams = new LinkedHashMap<>();
        teams.put(Side.RED, new Team("Red", Set.of(ALEX)));
        teams.put(Side.BLUE, new Team("Blue", Set.of(SAM)));
        return new MatchSummary("duel", Instant.parse("2026-12-07T18:00:00Z"), teams,
                List.of(round(1), round(2)), Map.of(ALEX, 2, SAM, 1), Optional.empty());
    }

    private static Bracket bracket() {
        return new Bracket("Red", List.of(
                new Bracket("Red", List.of(new Bracket("Red", List.of()), new Bracket("Green", List.of()))),
                new Bracket("Blue", List.of(new Bracket("Blue", List.of()), new Bracket("Gold", List.of())))));
    }

    @Test
    void storesAndReadsWholeTreesThroughTheService() {
        ReplayId replayId = ReplayId.random();
        Repository repository = new Repository(replayId, Document.empty());
        DefaultReplayMetadataService service = service(repository);
        List<Highlight> highlights = List.of(new Clutch(ALEX, 3), new Ace(SAM, 2));

        ReplayMetadata written = service.apply(MetadataMutation.builder(replayId)
                .expectedRevision(0L)
                .put(SUMMARY, summary())
                .put(ROUNDS, List.of(round(1), round(2), round(3)))
                .put(KILLS_BY_PLAYER, Map.of(ALEX, round(1).kills()))
                .put(BRACKET, bracket())
                .put(HIGHLIGHTS, highlights)
                .build()).toCompletableFuture().join();
        ReplayMetadata read = service.get(replayId).toCompletableFuture().join();
        List<MetadataRevision> history = service.history(replayId).toCompletableFuture().join();

        for (ReplayMetadata metadata : List.of(written, read, history.getLast().snapshot())) {
            assertEquals(summary(), metadata.value(SUMMARY).orElseThrow());
            assertEquals(3, metadata.value(ROUNDS).orElseThrow().size());
            assertEquals(round(1).kills(), metadata.value(KILLS_BY_PLAYER).orElseThrow().get(ALEX));
            assertEquals(bracket(), metadata.value(BRACKET).orElseThrow());
            assertEquals(highlights, metadata.value(HIGHLIGHTS).orElseThrow());
        }
    }

    @Test
    void storesTreesAsPlainJson() {
        Document stored = store(SUMMARY, summary());

        assertEquals(json("""
                {"mode":"duel","startedAt":"2026-12-07T18:00:00Z",
                 "teams":{"RED":{"name":"Red","members":["00000000-0000-0000-0000-00000000000a"]},
                          "BLUE":{"name":"Blue","members":["00000000-0000-0000-0000-00000000000b"]}},
                 "rounds":[
                   {"number":1,"winner":"RED","length":"PT1M35S","kills":[
                     {"killer":"00000000-0000-0000-0000-00000000000a","victim":"00000000-0000-0000-0000-00000000000b",
                      "weapon":"bow","at":"PT40S"},
                     {"killer":"00000000-0000-0000-0000-00000000000b","victim":"00000000-0000-0000-0000-00000000000a",
                      "at":"PT1M20S"}]},
                   {"number":2,"winner":"RED","length":"PT1M35S","kills":[
                     {"killer":"00000000-0000-0000-0000-00000000000a","victim":"00000000-0000-0000-0000-00000000000b",
                      "weapon":"bow","at":"PT40S"},
                     {"killer":"00000000-0000-0000-0000-00000000000b","victim":"00000000-0000-0000-0000-00000000000a",
                      "at":"PT1M20S"}]}],
                 "scores":{"00000000-0000-0000-0000-00000000000a":2,"00000000-0000-0000-0000-00000000000b":1}}
                """), stored.node("arena:summary").orElseThrow());
        assertEquals(json("""
                [{"type":"clutch","player":"00000000-0000-0000-0000-00000000000a","against":3}]
                """), store(HIGHLIGHTS, List.of(new Clutch(ALEX, 3))).node("arena:highlights").orElseThrow());
    }

    @Test
    void readsWhatGsonReflectionStoredBefore() {
        LegacyStats stats = new LegacyStats("castle", 7, List.of("alex", "sam"), Map.of("bow", 0.5));
        Document values = Document.of("arena:legacy", json(new Gson().toJson(stats)));
        ReplayId replayId = ReplayId.random();

        ReplayMetadata read = service(new Repository(replayId, values)).get(replayId).toCompletableFuture().join();

        assertEquals(stats, read.value(LEGACY).orElseThrow());
    }

    @Test
    void reportsThePathInsideABrokenTree() {
        String rounds = MetadataValues.text(MetadataValues.encode(ROUNDS, List.of(round(1), round(2))));
        String killer = "\"killer\":\"" + ALEX + "\"";
        int secondRound = rounds.indexOf(killer, rounds.indexOf(killer) + 1);
        String broken = rounds.substring(0, secondRound) + "\"killer\":\"not-a-uuid\""
                + rounds.substring(secondRound + killer.length());
        Document values = Document.of("arena:rounds", json(broken));
        ReplayId replayId = ReplayId.random();

        CompletionException failure = assertThrows(CompletionException.class,
                () -> service(new Repository(replayId, values)).get(replayId).toCompletableFuture().join());

        Throwable cause = failure.getCause().getCause();
        assertTrue(cause.getMessage().contains("[1].kills[0].killer: expected UUID, got \"not-a-uuid\""),
                cause.getMessage());
    }

    @Test
    void encodesPartialTreesForContainmentQueries() {
        Node probe = MetadataValues.encode(SUMMARY, new MatchSummary(
                null, null, Map.of(Side.RED, new Team(null, Set.of(ALEX))), null, null, Optional.empty()));

        assertEquals(json("""
                {"teams":{"RED":{"members":["00000000-0000-0000-0000-00000000000a"]}}}
                """), probe);
    }

    @Test
    void rejectsValuesOfAnotherType() {
        @SuppressWarnings({"unchecked", "rawtypes"})
        ReplayMetadataKey<Object> raw = (ReplayMetadataKey) ROUNDS;

        IllegalArgumentException wrongClass = assertThrows(IllegalArgumentException.class,
                () -> MetadataValues.encode(raw, "rounds"));
        IllegalArgumentException wrongElements = assertThrows(IllegalArgumentException.class,
                () -> MetadataValues.encode(raw, List.of("not a round")));

        assertTrue(wrongClass.getMessage().contains("java.util.List<"), wrongClass.getMessage());
        assertTrue(wrongElements.getMessage().startsWith("not a valid value for arena:rounds"),
                wrongElements.getMessage());
    }

    private static Node json(String text) {
        return JsonFormat.standard().read(text);
    }

    private static <T> Document store(ReplayMetadataKey<T> key, T value) {
        ReplayId replayId = ReplayId.random();
        Repository repository = new Repository(replayId, Document.empty());
        service(repository).apply(MetadataMutation.builder(replayId).expectedRevision(0L).put(key, value).build())
                .toCompletableFuture().join();
        return repository.current.values();
    }

    private static DefaultReplayMetadataService service(Repository repository) {
        MetadataRegistry registry = new MetadataRegistry();
        for (ReplayMetadataKey<?> key : List.of(SUMMARY, ROUNDS, KILLS_BY_PLAYER, BRACKET, HIGHLIGHTS, LEGACY)) {
            registry.register(key);
        }
        return new DefaultReplayMetadataService(repository, registry);
    }

    private static final class Repository implements MetadataRepository {
        private MetadataSnapshot current;
        private final List<MetadataRevisionRow> revisions = new ArrayList<>();

        private Repository(ReplayId replayId, Document values) {
            this.current = new MetadataSnapshot(replayId, "Replay", "", 0L, values);
        }

        @Override
        public CompletableFuture<Optional<MetadataSnapshot>> current(ReplayId replayId) {
            return CompletableFuture.completedFuture(Optional.of(current));
        }

        @Override
        public CompletableFuture<List<MetadataRevisionRow>> history(ReplayId replayId) {
            return CompletableFuture.completedFuture(List.copyOf(revisions));
        }

        @Override
        public CompletableFuture<MetadataSnapshot> apply(MetadataWrite command) {
            current = command.nextSnapshot();
            revisions.add(new MetadataRevisionRow(
                    command.nextSnapshot().revision(), command.committedAt(), command.operation(),
                    command.nextSnapshot()));
            return CompletableFuture.completedFuture(current);
        }
    }
}
