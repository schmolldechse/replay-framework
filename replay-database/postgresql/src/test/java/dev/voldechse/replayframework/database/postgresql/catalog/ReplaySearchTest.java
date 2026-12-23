package dev.voldechse.replayframework.database.postgresql.catalog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.node.NumberNode;
import dev.voldechse.replayframework.api.document.node.StringNode;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.metadata.QueryCapabilities;
import dev.voldechse.replayframework.api.metadata.ReplayMetadataKey;
import dev.voldechse.replayframework.api.query.MetadataPredicate;
import dev.voldechse.replayframework.api.query.ReplayPage;
import dev.voldechse.replayframework.api.query.ReplayQuery;
import dev.voldechse.replayframework.api.query.ReplayQuery.SortDirection;
import dev.voldechse.replayframework.api.query.ReplayQuery.SortField;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.core.port.ReplayRepository.ReplayRow;
import dev.voldechse.replayframework.database.postgresql.PersistenceTest;
import dev.voldechse.replayframework.database.postgresql.TestPlugin;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.UnaryOperator;
import net.kyori.adventure.key.Key;
import org.junit.jupiter.api.Test;

/** The search in the catalog: its filters, its orders and its pages. */
class ReplaySearchTest extends PersistenceTest {

    private static final ReplayMetadataKey<Integer> ROUND = ordered("example:round", Integer.class);

    @Test
    void findsByColumnsAndCounts() {
        ReplayId finale = available("Cup Finale", arena("castle"));
        ReplayId percent = available("cup 100% win", arena("desert"));
        create("Cup, still recorded", Document.of("example:arena", NumberNode.of(7)));

        assertEquals(Set.of(finale, percent), Set.copyOf(ids(query -> query
                .textContains("CUP").status(RecordingStatus.AVAILABLE))));
        assertEquals(List.of(percent), ids(query -> query.textContains("100%")));
        assertEquals(List.of(), ids(query -> query.textContains("cup_")), "no wildcard");
        assertEquals(List.of(finale), ids(query -> query.titleEquals("Cup Finale")));
        assertEquals(2, ids(query -> query.durationAtLeast(Duration.ofSeconds(60))
                .durationBelow(Duration.ofSeconds(61))).size());
        assertEquals(List.of(), ids(query -> query.adapterId("paper-1_0")));
        assertEquals(3, ids(query -> query.createdBetween(CREATED, CREATED.plusSeconds(1))).size());
        assertEquals(List.of(), ids(query -> query.createdBetween(CREATED.minusSeconds(1), CREATED)));
        ReplayPage<ReplayRow> counted = replays.page(
                ReplayQuery.builder().textContains("cup").countTotal().limit(1).build());
        assertEquals(3L, counted.totalCount().orElseThrow());
        assertEquals(1, counted.items().size());
        assertEquals(List.of("castle", "desert"), replays.metadataValues(ARENA.key(), 10));
        assertEquals(List.of("castle"), replays.metadataValues(ARENA.key(), 1));
    }

    @Test
    void findsByMetadata() {
        registry.register(TestPlugin.enabled(), ROUND);
        ReplayId first = create("1", arena("castle").with("example:round", NumberNode.of(1)));
        ReplayId second = create("2", arena("desert").with("example:round", NumberNode.of(2)));
        ReplayId third = create("3", Document.of("example:round", NumberNode.of(10)));

        assertEquals(List.of(first), ids(query -> query.where(ARENA, MetadataPredicate.equalTo("castle"))));
        assertEquals(Set.of(first, second), Set.copyOf(ids(query -> query.where(ARENA, MetadataPredicate.exists()))));
        assertEquals(Set.of(first, second), Set.copyOf(ids(query -> query
                .where(ARENA, MetadataPredicate.oneOf(List.of("castle", "desert", "moon"))))));
        assertEquals(Set.of(second, third), Set.copyOf(ids(query -> query
                .where(ROUND, MetadataPredicate.between(2, 10)))), "numbers are compared as numbers");
    }

    @Test
    void refusesKeysThatCannotBeAsked() {
        ReplayMetadataKey<String> unknown = ordered("example:unknown", String.class);
        ReplayMetadataKey<Duration> length = ordered("example:length", Duration.class);
        registry.register(TestPlugin.enabled(), length);

        assertThrows(IllegalStateException.class,
                () -> ids(query -> query.orderBy(unknown, SortDirection.ASCENDING)), "nobody registered it");
        assertThrows(IllegalArgumentException.class,
                () -> ids(query -> query.orderBy(length, SortDirection.ASCENDING)), "PostgreSQL cannot compare it");
    }

    /** Every order leads through all replays once, one by one, also where values are equal or missing. */
    @Test
    void everyOrderWalksThroughAllReplaysOnce() {
        registry.register(TestPlugin.enabled(), ROUND);
        List<ReplayId> all = List.of(
                create("a", Document.empty()),
                create("b", arena("castle").with("example:round", NumberNode.of(2))),
                create("b", arena("desert").with("example:round", NumberNode.of(10))),
                create("b", arena("desert").with("example:round", NumberNode.of(10))),
                create("c", Document.empty()),
                available("c", arena("castle")));

        List<UnaryOperator<ReplayQuery.Builder>> orders = new ArrayList<>();
        orders.add(UnaryOperator.identity());
        for (SortDirection direction : SortDirection.values()) {
            for (SortField field : SortField.values()) {
                orders.add(query -> query.orderBy(field, direction));
            }
            orders.add(query -> query.orderBy(ARENA, direction));
            orders.add(query -> query.orderBy(SortField.TITLE, direction).orderBy(ARENA, direction));
            orders.add(query -> query.orderBy(ARENA, direction).orderBy(ROUND, SortDirection.DESCENDING)
                    .orderBy(SortField.STATUS, direction));
        }
        for (UnaryOperator<ReplayQuery.Builder> order : orders) {
            List<ReplayId> walked = walk(order, all.size());
            assertEquals(Set.copyOf(all), Set.copyOf(walked));
            assertEquals(all.size(), walked.size(), "a replay came twice");
            assertEquals(ids(query -> order.apply(query).limit(100)), walked, "a page changes no order");
        }
        assertEquals(List.of(all.get(5), all.get(1)), walk(query -> query.where(ARENA, MetadataPredicate.equalTo("castle"))
                .orderBy(ROUND, SortDirection.ASCENDING), 2).reversed(), "a missing value comes last");
    }

    /** What a search asks for holds on every page, not only on the first. */
    @Test
    void aFilterHoldsOnEveryPage() {
        List<ReplayId> matching = List.of(
                create("a", arena("castle")), create("b", arena("castle")), create("b", arena("desert")));
        create("a", Document.empty());
        create("b", Document.empty());

        assertEquals(matching, walk(query -> query.where(ARENA, MetadataPredicate.exists())
                .orderBy(SortField.TITLE, SortDirection.ASCENDING)
                .orderBy(ARENA, SortDirection.ASCENDING), matching.size()));
    }

    /** PostgreSQL knows microseconds; two times that differ in nanoseconds only are equal to it. */
    @Test
    void pagesByValuesAsTheDatabaseComparesThem() {
        ReplayMetadataKey<Instant> played = ordered("example:played", Instant.class);
        ReplayMetadataKey<Double> rating = ordered("example:rating", Double.class);
        ReplayMetadataKey<UUID> match = ordered("example:match", UUID.class);
        ReplayMetadataKey<Boolean> ranked = ordered("example:ranked", Boolean.class);
        List.of(played, rating, match, ranked).forEach(key -> registry.register(TestPlugin.enabled(), key));
        for (int nanos : new int[] {123_456_100, 123_456_900, 123_457_000}) {
            create("Played", Document.builder()
                    .put("example:played", StringNode.of(CREATED.plusNanos(nanos).toString()))
                    .put("example:rating", nanos / 10.0)
                    .put("example:match", new UUID(nanos, 0).toString())
                    .put("example:ranked", nanos % 2 == 0)
                    .build());
        }

        for (ReplayMetadataKey<?> key : List.of(played, rating, match, ranked)) {
            for (SortDirection direction : SortDirection.values()) {
                assertEquals(3, Set.copyOf(walk(query -> query.orderBy(key, direction), 3)).size(),
                        key.key().asString());
            }
        }
        assertEquals(3, ids(query -> query.where(played,
                MetadataPredicate.between(CREATED, CREATED.plusSeconds(1)))).size());
    }

    @Test
    void refusesACursorOfAnotherQuery() {
        create("a", Document.empty());
        create("b", Document.empty());
        String cursor = replays.page(ReplayQuery.builder().limit(1)
                .orderBy(SortField.TITLE, SortDirection.ASCENDING).build()).nextCursor().orElseThrow();

        assertThrows(IllegalArgumentException.class, () -> ids(query -> query.cursor(cursor)));
        assertThrows(IllegalArgumentException.class, () -> ids(query -> query
                .orderBy(SortField.TITLE, SortDirection.DESCENDING).cursor(cursor)));
        assertThrows(IllegalArgumentException.class, () -> ids(query -> query.cursor("nonsense")));
        assertThrows(IllegalArgumentException.class, () -> ids(query -> query.cursor("bnVsbA")));
    }

    /** A page costs one question, however many replays are on it. */
    @Test
    void aPageIsOneStatement() {
        for (int index = 0; index < 20; index++) {
            create("Round " + index, arena("castle"));
        }
        ReplayQuery query = ReplayQuery.builder().where(ARENA, MetadataPredicate.equalTo("castle")).build();

        List<String> statements = database.statements(() -> assertEquals(20, replays.page(query).items().size()));

        assertEquals(1, statements.size(), statements.toString());
    }

    /** The index on the metadata helps only with some operators, not with the functions that do the same. */
    @Test
    void theIndexAnswersWhichReplaysHaveAKeyOrAValue() {
        database.execute("alter database " + database.name() + " set enable_seqscan = off");

        assertIndexed(MetadataPredicate.exists(), "metadata ? $1", "metadata ? 'example:arena'");
        assertIndexed(MetadataPredicate.equalTo("castle"), "metadata @> ",
                "metadata @> '{\"example:arena\": \"castle\"}'");
    }

    private void assertIndexed(MetadataPredicate<String> predicate, String sent, String condition) {
        String statement = database.statements(() -> ids(query -> query.where(ARENA, predicate))).getFirst();
        assertTrue(statement.contains(sent), statement);
        String plan = database.values("explain select 1 from replay_framework.replay where " + condition).toString();
        assertTrue(plan.contains("replay_metadata_idx"), plan);
    }

    private static <T> ReplayMetadataKey<T> ordered(String key, Class<T> type) {
        return ReplayMetadataKey.of(
                Key.key(key), type, QueryCapabilities.of(QueryCapabilities.Operation.ORDERING));
    }

    private List<ReplayId> ids(UnaryOperator<ReplayQuery.Builder> criteria) {
        return replays.page(criteria.apply(ReplayQuery.builder()).build()).items().stream()
                .map(ReplayRow::replayId).toList();
    }

    /** Follows the pages one replay at a time, and gives up when they do not end. */
    private List<ReplayId> walk(UnaryOperator<ReplayQuery.Builder> criteria, int expected) {
        List<ReplayId> walked = new ArrayList<>();
        Optional<String> cursor = Optional.empty();
        do {
            ReplayQuery.Builder query = criteria.apply(ReplayQuery.builder()).limit(1);
            cursor.ifPresent(query::cursor);
            ReplayPage<ReplayRow> page = replays.page(query.build());
            page.items().forEach(row -> walked.add(row.replayId()));
            cursor = page.nextCursor();
        } while (cursor.isPresent() && walked.size() <= expected);
        return walked;
    }
}
