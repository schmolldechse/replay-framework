package dev.voldechse.replayframework.database.postgresql;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Databases on a PostgreSQL server that belongs to the test run: the first
 * test starts it, and it stops with the JVM.
 */
final class TestDatabase {

    private static final String USER = "postgres";
    private static final AtomicInteger CREATED = new AtomicInteger();

    private TestDatabase() {
    }

    /** Creates an empty database that nobody else uses, and says how to reach it. */
    static PostgresModule.Configuration create() {
        String name = "test_" + CREATED.incrementAndGet();
        try (Connection connection = Server.RUNNING.getPostgresDatabase().getConnection();
                Statement statement = connection.createStatement()) {
            statement.execute("create database " + name);
        } catch (SQLException failure) {
            throw new IllegalStateException("could not create the database " + name, failure);
        }
        return new PostgresModule.Configuration(
                Server.RUNNING.getJdbcUrl(USER, name),
                USER,
                "the server trusts everybody on this machine",
                0,
                4,
                Duration.ofSeconds(5),
                Duration.ofSeconds(5),
                Duration.ofMinutes(5),
                Duration.ofMinutes(30),
                Duration.ofSeconds(30),
                Duration.ofSeconds(20));
    }

    private static final class Server {

        private static final EmbeddedPostgres RUNNING = start();

        private static EmbeddedPostgres start() {
            try {
                return EmbeddedPostgres.builder()
                        .setPGStartupWait(Duration.ofMinutes(1))
                        .start();
            } catch (IOException failure) {
                throw new UncheckedIOException("could not start PostgreSQL", failure);
            }
        }
    }
}
