package dev.voldechse.replayframework.database.postgresql.migration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import com.google.inject.Guice;
import com.google.inject.Injector;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.query.ReplayQuery;
import dev.voldechse.replayframework.core.port.ReplayRepository;
import dev.voldechse.replayframework.core.port.ReplayRepository.ReplayCreate;
import dev.voldechse.replayframework.database.postgresql.PostgresModule;
import dev.voldechse.replayframework.database.postgresql.TestDatabase;
import dev.voldechse.replayframework.database.postgresql.connection.ConnectionSettings;
import dev.voldechse.replayframework.database.postgresql.connection.Database;
import java.io.IOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** What the start of the plugin does with the databases it may meet. */
class SchemaMigrationTest {

    /** The migrations of a later version, which this one does not know. */
    private static final String NEXT_MINOR = "classpath:db/next-minor";
    private static final String NEXT_MAJOR = "classpath:db/next-major";
    private static final String BROKEN = "classpath:db/broken";
    private static final String ALL_TABLES = "select schemaname || '.' || tablename from pg_tables"
            + " where schemaname not in ('pg_catalog', 'information_schema') order by 1";

    private TestDatabase database;

    @BeforeEach
    void createDatabase() {
        database = TestDatabase.create();
    }

    /** Other plugins may use the same database, with their own tables and their own migrations. */
    @Test
    void startsBesideAnotherPluginAndLeavesItAlone() {
        database.execute("create table replay (id int); create table flyway_schema_history (version text, checksum int);"
                + " insert into flyway_schema_history values ('1', 42)");

        start().close();

        assertEquals(List.of("flyway_schema_history", "replay"),
                database.values("select tablename from pg_tables where schemaname = 'public' order by 1"));
        assertEquals("1", database.value("select count(*) from public.flyway_schema_history"));
    }

    /** Work on a large table takes longer than any statement of the running plugin may. */
    @Test
    void aMigrationMayTakeLongerThanAStatement() {
        database.execute("alter database " + database.name() + " set statement_timeout = '1s'");

        migrate(NEXT_MINOR);
    }

    /** Somebody else may have created the schema for a user that must not create any. */
    @Test
    void aUserNeedsNoMoreThanTheSchema() {
        String user = "limited_" + database.name();
        database.execute("create role " + user + " login; revoke all on database " + database.name() + " from public;"
                + " grant connect on database " + database.name() + " to " + user + ";"
                + " create schema replay_framework authorization " + user);

        try (Server server = start(database.settings(user))) {
            server.create("Recorded with few permissions");
        }
        assertEquals(user, database.value("select distinct tableowner from pg_tables"
                + " where schemaname = 'replay_framework'"));
    }

    /** Servers that share a database are updated one after the other. */
    @Test
    void anUpdateKeepsTheReplaysAndLetsOlderServersWorkOn() {
        try (Server older = start()) {
            older.create("Recorded before the update");
            migrate(NEXT_MINOR);
            older.create("Recorded by a server that still runs the older version");
        }
        try (Server restarted = start()) {
            assertEquals(2, restarted.replays().page(ReplayQuery.builder().build()).items().size());
        }
    }

    @Test
    void aDatabaseOfANewerMajorVersionIsRefusedAndTheReasonNamed() {
        migrate(NEXT_MAJOR);

        IllegalStateException refused = assertThrows(IllegalStateException.class, this::migrate);

        assertEquals("the database belongs to version 2 of the plugin, this is version 1: update this server",
                refused.getMessage());
    }

    @Test
    void aFailedMigrationLeavesTheDatabaseAsItWas() {
        migrate();
        List<String> before = database.values(ALL_TABLES);

        assertThrows(RuntimeException.class, () -> migrate(BROKEN));

        assertEquals(before, database.values(ALL_TABLES));
        start().close();
    }

    @Test
    void serversThatStartTogetherMigrateOnce() throws Exception {
        List<Callable<Void>> servers = IntStream.range(0, 4).<Callable<Void>>mapToObj(_ -> () -> {
            start().close();
            return null;
        }).toList();
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (Future<Void> server : executor.invokeAll(servers)) {
                server.get();
            }
        }
        assertEquals("1", database.value(
                "select count(*) from replay_framework.flyway_schema_history where type = 'SQL'"));
    }

    @Test
    void aServerThatDiedWhileItMigratedStopsNobody() throws Exception {
        FutureTask<Void> dying = new FutureTask<>(() -> migrate(NEXT_MINOR), null);
        Thread.startVirtualThread(dying);
        while (database.value("select count(*) from pg_stat_activity where datname = current_database()"
                + " and query like '%pg_sleep%' and pid <> pg_backend_pid() and state = 'active'").equals("0")) {
            Thread.sleep(20);
        }
        database.execute("select pg_terminate_backend(pid) from pg_stat_activity"
                + " where datname = current_database() and pid <> pg_backend_pid()");
        assertThrows(Exception.class, dying::get);

        assertTimeoutPreemptively(Duration.ofSeconds(20), () -> migrate(NEXT_MINOR));
    }

    /**
     * A database that has applied a migration refuses to start with another
     * content of it. Once a version is released, its line in the list must
     * stay as it is, and a change becomes a new migration.
     */
    @Test
    void everyMigrationIsTheOneThatIsListed() throws Exception {
        Map<String, String> listed = text("/db/migrations.sha256").lines()
                .map(line -> line.split(" +"))
                .collect(Collectors.toMap(entry -> entry[1], entry -> entry[0]));

        assertEquals(new TreeMap<>(listed), new TreeMap<>(checksums()), "see db/migrations.sha256");
    }

    private static Map<String, String> checksums() throws IOException, URISyntaxException {
        Path directory = Path.of(Objects.requireNonNull(
                SchemaMigration.class.getResource("/db/migration/V1.0__create_replay_catalog.sql")).toURI()).getParent();
        try (Stream<Path> migrations = Files.list(directory)) {
            return migrations.map(path -> path.getFileName().toString()).collect(Collectors.toMap(
                    name -> name, name -> sha256("/db/migration/" + name)));
        }
    }

    private static String sha256(String resource) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(text(resource).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    /** The content with the line ends it has in the repository. */
    private static String text(String resource) {
        try (InputStream input = SchemaMigrationTest.class.getResourceAsStream(resource)) {
            return new String(Objects.requireNonNull(input, resource).readAllBytes(), StandardCharsets.UTF_8)
                    .replace("\r\n", "\n");
        } catch (IOException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private void migrate(String... added) {
        List<String> locations = Stream.concat(Stream.of("classpath:db/migration"), Stream.of(added)).toList();
        new SchemaMigration(database.settings(Duration.ofSeconds(1)), locations).migrate();
    }

    private Server start() {
        return start(database.settings());
    }

    private static Server start(ConnectionSettings settings) {
        Injector injector = Guice.createInjector(new PostgresModule(Database.open(settings)));
        return new Server(injector.getInstance(ReplayRepository.class), injector.getInstance(Database.class));
    }

    /** A server that runs this version of the plugin. */
    private record Server(ReplayRepository replays, Database transactions) implements AutoCloseable {

        void create(String title) {
            replays.create(new ReplayCreate(ReplayId.random(), title, "", "paper-26_2", 776, 1, 1,
                    Instant.parse("2026-12-23T12:00:00Z"), Document.empty()));
        }

        @Override
        public void close() {
            transactions.close();
        }
    }
}
