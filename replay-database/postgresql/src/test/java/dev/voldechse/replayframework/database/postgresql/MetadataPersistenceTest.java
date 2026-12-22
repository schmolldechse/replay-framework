package dev.voldechse.replayframework.database.postgresql;

import com.google.inject.Guice;
import com.google.inject.Injector;
import com.zaxxer.hikari.HikariDataSource;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.failure.ReplayFailureCode;
import dev.voldechse.replayframework.api.failure.ReplayStorageException;
import dev.voldechse.replayframework.api.document.node.StringNode;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.marker.Marker;
import dev.voldechse.replayframework.api.marker.ReplayMarkers;
import dev.voldechse.replayframework.api.metadata.MetadataMutation;
import dev.voldechse.replayframework.api.metadata.MetadataRevisionOperation;
import dev.voldechse.replayframework.api.metadata.QueryCapabilities;
import dev.voldechse.replayframework.api.metadata.ReplayMetadataKey;
import dev.voldechse.replayframework.api.metadata.UnknownMetadataValue;
import dev.voldechse.replayframework.api.query.MetadataPredicate;
import dev.voldechse.replayframework.api.query.ReplayQuery;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.api.replay.ReplayNotFoundException;
import dev.voldechse.replayframework.api.replay.ReplayStateException;
import dev.voldechse.replayframework.core.metadata.DefaultReplayMetadataService;
import dev.voldechse.replayframework.core.metadata.MetadataRegistry;
import dev.voldechse.replayframework.core.port.MetadataRepository;
import dev.voldechse.replayframework.core.port.ReplayRepository;
import dev.voldechse.replayframework.core.recording.publication.MetadataMarkerWriter;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import net.kyori.adventure.key.Key;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Focused PostgreSQL contract test for native enums, atomic metadata revisions and JSONB queries.
 *
 * <p>Set {@code REPLAY_POSTGRES_JDBC_URL}, {@code REPLAY_POSTGRES_USERNAME} and
 * {@code REPLAY_POSTGRES_PASSWORD} to run it against a disposable PostgreSQL database.</p>
 */
class MetadataPersistenceTest {
    private Injector injector;
    private HibernateSessionFactory sessionFactory;
    private HikariDataSource dataSource;
    private ReplayRepository replayRepository;
    private MetadataRepository metadataRepository;
    private DefaultReplayMetadataService metadataService;
    private ReplayId replayId;
    private final List<ReplayId> searched = new ArrayList<>();

    @BeforeEach
    void setUp() {
        String jdbcUrl = System.getenv("REPLAY_POSTGRES_JDBC_URL");
        Assumptions.assumeTrue(
                jdbcUrl != null && !jdbcUrl.isBlank(),
                "REPLAY_POSTGRES_JDBC_URL is not configured");

        String username = System.getenv().getOrDefault("REPLAY_POSTGRES_USERNAME", "postgres");
        String password = System.getenv().getOrDefault("REPLAY_POSTGRES_PASSWORD", "postgres");
        PostgresModule.Configuration configuration = new PostgresModule.Configuration(
                jdbcUrl,
                username,
                password,
                0,
                4,
                Duration.ofSeconds(5),
                Duration.ofSeconds(5),
                Duration.ofMinutes(5),
                Duration.ofMinutes(30),
                Duration.ofSeconds(30),
                Duration.ofSeconds(20));
        injector = Guice.createInjector(new PostgresModule(configuration));
        sessionFactory = injector.getInstance(HibernateSessionFactory.class);
        dataSource = injector.getInstance(HikariDataSource.class);
        replayRepository = injector.getInstance(ReplayRepository.class);
        metadataRepository = injector.getInstance(MetadataRepository.class);
        MetadataRegistry registry = injector.getInstance(MetadataRegistry.class);
        metadataService = new DefaultReplayMetadataService(metadataRepository, registry, Runnable::run);
    }

    @AfterEach
    void tearDown() throws Exception {
        if (replayId != null && dataSource != null) {
            try (Connection connection = dataSource.getConnection();
                    PreparedStatement statement = connection.prepareStatement(
                            "delete from replay where id = ?")) {
                statement.setObject(1, replayId.value());
                statement.executeUpdate();
            }
        }
        for (ReplayId created : searched) {
            execute("delete from replay where id = ?", created.value());
        }
        if (sessionFactory != null) {
            sessionFactory.close();
        }
    }

    @Test
    void aDatabaseFailureReachesTheCallerAsAStorageFailure() {
        ReplayStorageException failure = assertThrows(ReplayStorageException.class, () -> sessionFactory
                .inTransaction(session -> session
                        .createNativeQuery("select * from no_such_table", Object.class)
                        .getResultList()));

        assertEquals(ReplayFailureCode.DATABASE_ERROR, failure.code());
    }

    @Test
    void persistsNativeEnumsRevisionHistoryAndTypedJsonbQuery() throws Exception {
        ReplayMetadataKey<String> arenaKey = stringKey("example:arena");
        metadataService.register(TestPlugin.enabled(), arenaKey);
        replayId = ReplayId.random();
        replayRepository.create(new ReplayRepository.ReplayCreate(
                replayId,
                "Integration replay",
                "metadata persistence",
                "paper-26_2",
                774,
                1,
                1,
                Instant.parse("2026-08-24T12:00:00Z"),
                dev.voldechse.replayframework.api.document.node.Document.empty()));

        var initial = metadataService.get(replayId).toCompletableFuture().join();
        var updated = metadataService.apply(
                dev.voldechse.replayframework.api.metadata.MetadataMutation.builder(replayId)
                        .expectedRevision(initial.revision())
                        .put(arenaKey, "castle")
                        .build()).toCompletableFuture().join();

        assertEquals(1L, updated.revision());
        assertEquals("castle", updated.value(arenaKey).orElseThrow());
        assertEquals(
                List.of(MetadataRevisionOperation.RECORDED, MetadataRevisionOperation.SET),
                metadataService.history(replayId).toCompletableFuture().join().stream()
                        .map(revision -> revision.operation())
                        .toList());

        var page = replayRepository.page(ReplayQuery.builder()
                .where(arenaKey, MetadataPredicate.equalTo("castle"))
                .build());
        assertEquals(List.of(replayId), page.items().stream()
                .map(ReplayRepository.ReplayRow::replayId)
                .toList());

        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "select pg_typeof(status)::text, "
                                + "pg_typeof(store_id)::text, "
                                + "pg_typeof(metadata)::text, "
                                + "(select pg_typeof(operation)::text from metadata_revision "
                                + "where replay_id = r.id and revision = 1) "
                                + "from replay r where id = ?")) {
            statement.setObject(1, replayId.value());
            try (ResultSet result = statement.executeQuery()) {
                assertTrue(result.next());
                assertEquals("replay_status", result.getString(1));
                assertEquals("uuid", result.getString(2));
                assertEquals("jsonb", result.getString(3));
                assertEquals("replay_metadata_revision_operation", result.getString(4));
            }
        }
    }

    @Test
    void keepsUnknownKeysAcrossPatchAndRemoval() throws Exception {
        ReplayMetadataKey<String> arenaKey = stringKey("example:arena");
        metadataService.register(TestPlugin.enabled(), arenaKey);
        replayId = ReplayId.random();
        replayRepository.create(new ReplayRepository.ReplayCreate(
                replayId,
                "Unknown key replay",
                "",
                "paper-26_2",
                774,
                1,
                1,
                Instant.parse("2026-12-15T12:00:00Z"),
                dev.voldechse.replayframework.api.document.node.Document.empty()));

        metadataService.apply(MetadataMutation.builder(replayId)
                .expectedRevision(0L)
                .put(arenaKey, "castle")
                .build()).toCompletableFuture().join();
        var withUnknown = metadataService.apply(MetadataMutation.builder(replayId)
                .expectedRevision(1L)
                .putRaw(Key.key("other:key"), StringNode.of("kept"))
                .build()).toCompletableFuture().join();

        assertEquals("castle", withUnknown.value(arenaKey).orElseThrow());
        assertEquals(Optional.of("\"kept\""),
                withUnknown.unknown(Key.key("other:key")).map(UnknownMetadataValue::display));

        var patched = metadataService.apply(MetadataMutation.builder(replayId)
                .expectedRevision(2L)
                .title("Renamed")
                .build()).toCompletableFuture().join();

        assertEquals("Renamed", patched.title());
        assertEquals("castle", patched.value(arenaKey).orElseThrow());
        assertEquals(Optional.of("\"kept\""),
                patched.unknown(Key.key("other:key")).map(UnknownMetadataValue::display));

        var removed = metadataService.apply(MetadataMutation.builder(replayId)
                .expectedRevision(3L)
                .remove(Key.key("other:key"))
                .build()).toCompletableFuture().join();

        assertTrue(removed.unknownKeys().isEmpty());
        assertEquals(Optional.of("castle"), removed.value(arenaKey));
        assertTrue(metadataService.history(replayId).toCompletableFuture().join().get(2)
                .snapshot().unknownKeys().contains(Key.key("other:key")));
    }

    @Test
    void theHistoryKeepsWhatWasRecordedAndComesInPages() {
        ReplayMetadataKey<String> arenaKey = stringKey("example:arena");
        metadataService.register(TestPlugin.enabled(), arenaKey);
        Instant createdAt = Instant.parse("2026-12-22T12:00:00Z");
        replayId = ReplayId.random();
        replayRepository.create(new ReplayRepository.ReplayCreate(
                replayId, "Round 7", "as recorded", "paper-26_2", 774, 1, 1, createdAt, Document.empty()));
        assertEquals(List.of("0 Round 7"), states(metadataRepository.history(replayId, OptionalLong.empty(), 10)));

        metadataService.apply(MetadataMutation.builder(replayId).expectedRevision(0L).title("Final").build())
                .toCompletableFuture().join();
        metadataService.apply(MetadataMutation.builder(replayId).expectedRevision(1L).put(arenaKey, "castle").build())
                .toCompletableFuture().join();
        metadataService.apply(MetadataMutation.builder(replayId).expectedRevision(2L).title("Final 2026").build())
                .toCompletableFuture().join();

        var newest = metadataRepository.history(replayId, OptionalLong.empty(), 2);
        assertEquals(List.of("3 Final 2026", "2 Final"), states(newest));
        assertEquals(Optional.of(StringNode.of("castle")), newest.get(1).snapshot().values().node("example:arena"));
        var rest = metadataRepository.history(replayId, OptionalLong.of(2L), 10);
        assertEquals(List.of("1 Final", "0 Round 7"), states(rest));
        assertEquals("as recorded", rest.getLast().snapshot().description());
        assertEquals(createdAt, rest.getLast().timestamp());
        assertEquals(MetadataRevisionOperation.RECORDED, rest.getLast().operation());
        assertEquals(Document.empty(), rest.getFirst().snapshot().values());
        assertEquals(List.of(), metadataRepository.history(replayId, OptionalLong.of(0L), 10));
        assertThrows(ReplayNotFoundException.class,
                () -> metadataRepository.history(ReplayId.random(), OptionalLong.empty(), 10));
    }

    private static List<String> states(List<MetadataRepository.MetadataRevisionRow> rows) {
        return rows.stream().map(row -> row.revision() + " " + row.snapshot().title()).toList();
    }

    @Test
    void whatTheRecordingWritesIsNoRevisionAndEndsWithIt() {
        replayId = ReplayId.random();
        replayRepository.create(new ReplayRepository.ReplayCreate(
                replayId, "Marked", "", "paper-26_2", 774, 1, 1, Instant.now(), Document.empty()));
        MetadataMarkerWriter writer = new MetadataMarkerWriter(metadataRepository);
        List<Marker> markers = new ArrayList<>();
        for (int second = 0; second < 50; second++) {
            markers.add(new Marker(Duration.ofSeconds(second), Key.key("example:kill"), Document.empty(), Optional.empty()));
            writer.write(replayId, List.copyOf(markers));
        }

        assertEquals(50, metadataService.get(replayId).toCompletableFuture().join()
                .value(ReplayMarkers.KEY).orElseThrow().size());
        assertEquals(1, metadataRepository.history(replayId, OptionalLong.empty(), 10).size());

        replayRepository.transition(new ReplayRepository.ReplayTransition(
                replayId, RecordingStatus.INITIALIZING, RecordingStatus.FAILED,
                Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.of(new ReplayRepository.FailureDetails(
                        ReplayFailureCode.STORAGE_ERROR, "disk full", Instant.now())),
                Optional.empty()));
        assertThrows(ReplayStateException.class, () -> writer.write(replayId, List.of(
                new Marker(Duration.ofSeconds(99), Key.key("example:kill"), Document.empty(), Optional.empty()))));
    }

    @Test
    void markersAndMutationsAtTheSameTimeLoseNothing() throws Exception {
        replayId = ReplayId.random();
        replayRepository.create(new ReplayRepository.ReplayCreate(
                replayId, "Busy", "", "paper-26_2", 774, 1, 1, Instant.now(), Document.empty()));
        MetadataMarkerWriter writer = new MetadataMarkerWriter(metadataRepository);
        FutureTask<Void> marking = new FutureTask<>(() -> {
            for (int second = 0; second < 40; second++) {
                writer.write(replayId, List.of(new Marker(
                        Duration.ofSeconds(second), Key.key("example:kill"), Document.empty(), Optional.empty())));
            }
            return null;
        });
        Thread.startVirtualThread(marking);
        for (long revision = 0; revision < 40; revision++) {
            metadataService.apply(MetadataMutation.builder(replayId).expectedRevision(revision)
                    .title("Title " + revision).build()).toCompletableFuture().join();
        }
        marking.get(30, TimeUnit.SECONDS);

        var current = metadataService.get(replayId).toCompletableFuture().join();
        assertEquals("Title 39", current.title());
        assertEquals(40L, current.revision());
        assertEquals(40, current.value(ReplayMarkers.KEY).orElseThrow().size());
    }

    @Test
    void searchesByTextAndDurationCountsAndListsValues() throws Exception {
        // a marker of its own keeps other rows of the database out
        String marker = UUID.randomUUID().toString().substring(0, 8);
        long prefix = UUID.randomUUID().getMostSignificantBits();
        ReplayId first = available(new UUID(prefix, 1), marker + " Finale", "", 30, "duel-" + marker);
        ReplayId second = available(new UUID(prefix, 2), "Round", "the " + marker + " FINALE", 30, "duel-" + marker);
        ReplayId third = available(new UUID(prefix, 3), marker + " 100% win", "", 30, "ffa-" + marker);
        // same duration and a later id, but it does not match the search
        available(new UUID(prefix, 4), "unrelated", "", 30, "ffa-" + marker);

        var all = page(ReplayQuery.builder().textContains(marker.toUpperCase()).countTotal());
        assertEquals(3L, all.totalCount().orElseThrow());
        assertEquals(List.of(first, second), ids(page(ReplayQuery.builder()
                .textContains("finale").durationBelow(Duration.ofSeconds(31))
                .orderBy(ReplayQuery.SortField.DURATION, ReplayQuery.SortDirection.ASCENDING))).stream()
                .filter(searched::contains).toList());
        assertEquals(List.of(third), ids(page(ReplayQuery.builder().textContains(marker + " 100%"))));
        assertEquals(List.of(), ids(page(ReplayQuery.builder().textContains(marker + "_"))));
        assertEquals(List.of(), ids(page(ReplayQuery.builder()
                .textContains(marker).durationAtLeast(Duration.ofSeconds(31)))));

        List<ReplayId> walked = new ArrayList<>();
        Optional<String> cursor = Optional.empty();
        do {
            ReplayQuery.Builder query = ReplayQuery.builder().textContains(marker).countTotal().limit(1)
                    .orderBy(ReplayQuery.SortField.DURATION, ReplayQuery.SortDirection.ASCENDING);
            cursor.ifPresent(query::cursor);
            var step = page(query);
            assertEquals(3L, step.totalCount().orElseThrow());
            walked.addAll(ids(step));
            cursor = step.nextCursor();
        } while (cursor.isPresent() && walked.size() < 5);
        assertEquals(List.of(first, second, third), walked);

        assertEquals(List.of("duel-" + marker, "ffa-" + marker),
                replayRepository.metadataValues(Key.key("example:category"), 1000)
                        .stream().filter(value -> value.endsWith(marker)).toList());
    }

    private ReplayId available(UUID id, String title, String description, int seconds, String category)
            throws Exception {
        ReplayId created = new ReplayId(id);
        replayRepository.create(new ReplayRepository.ReplayCreate(
                created, title, description, "paper-26_2", 774, 1, 1,
                Instant.parse("2026-12-08T12:00:00Z"), dev.voldechse.replayframework.api.document.node.Document.empty()));
        searched.add(created);
        execute("update replay set status = 'AVAILABLE', completion_reason = 'MANUAL', completed_at = now(),"
                        + " manifest_sha256 = repeat('0', 64), store_id = gen_random_uuid(), duration_nanos = ?, metadata = jsonb_build_object('example:category', ?::text) where id = ?",
                Duration.ofSeconds(seconds).toNanos(), category, id);
        return created;
    }

    private void execute(String sql, Object... values) throws Exception {
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int i = 0; i < values.length; i++) {
                statement.setObject(i + 1, values[i]);
            }
            statement.executeUpdate();
            if (!connection.getAutoCommit()) {
                connection.commit();
            }
        }
    }

    private dev.voldechse.replayframework.api.query.ReplayPage<ReplayRepository.ReplayRow> page(
            ReplayQuery.Builder query) {
        return replayRepository.page(query.build());
    }

    private static List<ReplayId> ids(
            dev.voldechse.replayframework.api.query.ReplayPage<ReplayRepository.ReplayRow> page) {
        return page.items().stream().map(ReplayRepository.ReplayRow::replayId).toList();
    }

    @Test
    void deletesAFailedReplayThatKeepsItsFailureWhileDeleting() {
        replayId = ReplayId.random();
        Instant createdAt = Instant.parse("2026-12-09T10:00:00Z");
        replayRepository.create(new ReplayRepository.ReplayCreate(
                replayId, "Failed replay", "", "paper-26_2", 774, 1, 1,
                createdAt,
                dev.voldechse.replayframework.api.document.node.Document.empty()));
        replayRepository.transition(new ReplayRepository.ReplayTransition(
                replayId, dev.voldechse.replayframework.api.recording.RecordingStatus.INITIALIZING,
                dev.voldechse.replayframework.api.recording.RecordingStatus.FAILED,
                java.util.Optional.empty(), java.util.Optional.empty(), java.util.Optional.empty(),
                java.util.Optional.of(new ReplayRepository.FailureDetails(
                        dev.voldechse.replayframework.api.failure.ReplayFailureCode.STORAGE_ERROR,
                        "disk full", createdAt.plusSeconds(5))),
                java.util.Optional.empty()));

        var deleting = replayRepository.transition(new ReplayRepository.ReplayTransition(
                replayId, dev.voldechse.replayframework.api.recording.RecordingStatus.FAILED,
                dev.voldechse.replayframework.api.recording.RecordingStatus.DELETING,
                java.util.Optional.empty(), java.util.Optional.empty(), java.util.Optional.empty(),
                java.util.Optional.empty(), java.util.Optional.empty()));

        assertEquals("disk full", deleting.failureDescription().orElseThrow());
        replayRepository.delete(replayId);
        assertTrue(replayRepository.find(replayId).isEmpty());
    }

    record Kill(String killer, String victim, Duration at) {
    }

    record Round(Integer number, String winner, List<Kill> kills) {
    }

    record Match(String mode, List<Round> rounds, Map<String, Integer> scores) {
    }

    @Test
    void storesTreesInJsonbAndFindsThemByAPartialTree() {
        ReplayMetadataKey<Match> matchKey = ReplayMetadataKey.of(
                Key.key("example:match"), Match.class,
                QueryCapabilities.of(QueryCapabilities.Operation.CONTAINMENT));
        metadataService.register(TestPlugin.enabled(), matchKey);
        replayId = ReplayId.random();
        replayRepository.create(new ReplayRepository.ReplayCreate(
                replayId, "Tree replay", "metadata trees", "paper-26_2", 774, 1, 1,
                Instant.parse("2026-12-07T12:00:00Z"), dev.voldechse.replayframework.api.document.node.Document.empty()));
        Match match = new Match("duel",
                List.of(new Round(1, "alex", List.of(new Kill("alex", "sam", Duration.ofSeconds(12)))),
                        new Round(2, "sam", List.of(new Kill("sam", "alex", Duration.ofSeconds(30)),
                                new Kill("sam", "kim", Duration.ofSeconds(31))))),
                Map.of("alex", 1, "sam", 2));

        metadataService.apply(dev.voldechse.replayframework.api.metadata.MetadataMutation.builder(replayId)
                .expectedRevision(0L).put(matchKey, match).build()).toCompletableFuture().join();

        assertEquals(match, metadataService.get(replayId).toCompletableFuture().join().value(matchKey).orElseThrow());
        Match samKilledKim = new Match(null,
                List.of(new Round(null, null, List.of(new Kill("sam", "kim", null)))), null);
        Match kimKilledSam = new Match(null,
                List.of(new Round(null, null, List.of(new Kill("kim", "sam", null)))), null);
        assertEquals(List.of(replayId), ids(MetadataPredicate.contains(samKilledKim), matchKey));
        assertEquals(List.of(), ids(MetadataPredicate.contains(kimKilledSam), matchKey));
    }

    private <T> List<ReplayId> ids(MetadataPredicate<T> predicate, ReplayMetadataKey<T> key) {
        return replayRepository.page(ReplayQuery.builder().where(key, predicate).build()).items().stream()
                .map(ReplayRepository.ReplayRow::replayId)
                .filter(replayId::equals)
                .toList();
    }

    private static ReplayMetadataKey<String> stringKey(String name) {
        return ReplayMetadataKey.of(
                Key.key(name),
                String.class,
                QueryCapabilities.of(
                        QueryCapabilities.Operation.EQUALITY,
                        new QueryCapabilities.Operation[]{
                                QueryCapabilities.Operation.EXISTENCE}));
    }
}
