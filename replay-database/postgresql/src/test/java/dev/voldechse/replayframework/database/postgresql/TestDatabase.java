package dev.voldechse.replayframework.database.postgresql;

import dev.voldechse.replayframework.database.postgresql.connection.ConnectionSettings;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * An empty database that nobody else uses, on a PostgreSQL server that belongs
 * to the test run: the first test starts it, and it stops with the JVM.
 *
 * @param name its name on the server
 */
public record TestDatabase(String name) {

    private static final String USER = "postgres";
    private static final AtomicInteger CREATED = new AtomicInteger();

    /** Creates a database. */
    public static TestDatabase create() {
        TestDatabase database = new TestDatabase("test_" + CREATED.incrementAndGet());
        new TestDatabase(USER).execute("create database " + database.name());
        return database;
    }

    /** How the plugin reaches it. */
    public ConnectionSettings settings() {
        return settings(Duration.ofSeconds(20));
    }

    /** How a plugin reaches it whose statements may only take so long. */
    public ConnectionSettings settings(Duration statementTimeout) {
        return settings(USER, statementTimeout);
    }

    /** How a plugin reaches it as another user than the one who owns everything. */
    public ConnectionSettings settings(String user) {
        return settings(user, Duration.ofSeconds(20));
    }

    private ConnectionSettings settings(String user, Duration statementTimeout) {
        return new ConnectionSettings(
                Server.RUNNING.getJdbcUrl(user, name),
                user,
                "the server trusts everybody on this machine",
                0,
                4,
                Duration.ofSeconds(5),
                Duration.ofSeconds(5),
                Duration.ofMinutes(5),
                Duration.ofMinutes(30),
                Duration.ofSeconds(30),
                statementTimeout);
    }

    /** Runs SQL past the plugin, as another program would. */
    public void execute(String sql) {
        ask(sql, statement -> statement.execute(sql));
    }

    /** The only value of a query. */
    public String value(String sql) {
        return values(sql).getFirst();
    }

    /** The first column of a query. */
    public List<String> values(String sql) {
        return ask(sql, statement -> {
            List<String> values = new ArrayList<>();
            try (ResultSet result = statement.executeQuery(sql)) {
                while (result.next()) {
                    values.add(result.getString(1));
                }
            }
            return values;
        });
    }

    /** The statements the database gets while something runs, without those that open and end transactions. */
    public List<String> statements(Runnable action) {
        String mine = " from pg_stat_statements s join pg_database d on d.oid = s.dbid and d.datname = '" + name + "'"
                + " where s.query !~* '^(begin|commit|rollback|set|show)' and s.query !~ 'pg_stat_statements|pg_type'";
        execute("create extension if not exists pg_stat_statements with schema public");
        execute("select public.pg_stat_statements_reset()");
        action.run();
        return values("select repeat(s.query || chr(10), s.calls::int)" + mine.replace("from ", "from public."));
    }

    private <T> T ask(String sql, Question<T> question) {
        try (Connection connection = DriverManager.getConnection(Server.RUNNING.getJdbcUrl(USER, name), USER, "");
                Statement statement = connection.createStatement()) {
            return question.ask(statement);
        } catch (SQLException failure) {
            throw new IllegalStateException(failure.getMessage() + ": " + sql, failure);
        }
    }

    private interface Question<T> {
        T ask(Statement statement) throws SQLException;
    }

    private static final class Server {

        private static final EmbeddedPostgres RUNNING = start();

        private static EmbeddedPostgres start() {
            try {
                return EmbeddedPostgres.builder()
                        .setPGStartupWait(Duration.ofMinutes(1))
                        .setServerConfig("shared_preload_libraries", "pg_stat_statements")
                        .start();
            } catch (IOException failure) {
                throw new UncheckedIOException("could not start PostgreSQL", failure);
            }
        }
    }
}
