package dev.voldechse.replayframework.database.postgresql.connection;

import com.zaxxer.hikari.HikariDataSource;
import dev.voldechse.replayframework.api.failure.ReplayStorageException;
import dev.voldechse.replayframework.database.postgresql.migration.SchemaMigration;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Function;
import org.flywaydb.core.api.FlywayException;
import org.jooq.DSLContext;
import org.jooq.Log;
import org.jooq.SQLDialect;
import org.jooq.conf.RenderQuotedNames;
import org.jooq.conf.Settings;
import org.jooq.exception.DataAccessException;
import org.jooq.impl.DSL;
import org.jooq.tools.JooqLogger;

/**
 * Runs units of work in transactions.
 *
 * <p>This is the only place that knows jOOQ's configuration. It is shared by
 * all threads and never changed after the start. A unit of work gets a context
 * of its own and must not keep it.</p>
 *
 * <p>A transaction blocks its caller, which must be a virtual thread and never
 * the server thread. How many run at once is decided by the connection pool
 * alone.</p>
 */
public final class Database implements AutoCloseable {

    private static final Duration CLOSE_TIMEOUT = Duration.ofSeconds(30);
    /** SQL state classes of a refused connection: network, login, unknown database, server starting or stopping. */
    private static final Set<String> NO_CONNECTION = Set.of("08", "28", "3D", "57");

    static {
        // jOOQ logs a banner when it is loaded and warns about every PostgreSQL older than its newest one.
        JooqLogger.globalThreshold(Log.Level.ERROR);
    }

    private final HikariDataSource connections;
    private final DSLContext context;
    /** Every transaction holds the read lock, so closing can wait for the running ones. */
    private final ReentrantReadWriteLock transactions = new ReentrantReadWriteLock();
    private final AtomicBoolean closed = new AtomicBoolean();

    /**
     * Brings the schema up to date and opens the connections.
     *
     * @throws ReplayStorageException when the server cannot be reached or refuses the login
     */
    public static Database open(ConnectionSettings settings) {
        try {
            new SchemaMigration(settings).migrate();
        } catch (FlywayException failure) {
            for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
                if (cause instanceof SQLException refused && refused.getSQLState() != null
                        && NO_CONNECTION.contains(refused.getSQLState().substring(0, 2))) {
                    throw ReplayStorageException.database("No connection to " + settings.jdbcUrl() + " as user "
                            + settings.username() + ": " + refused.getMessage(), failure);
                }
            }
            throw failure;
        }
        return new Database(ConnectionPool.open(settings));
    }

    private Database(HikariDataSource connections) {
        this.connections = Objects.requireNonNull(connections, "connections");
        this.context = DSL.using(connections, SQLDialect.POSTGRES, new Settings()
                .withRenderQuotedNames(RenderQuotedNames.EXPLICIT_DEFAULT_UNQUOTED)
                .withExecuteLogging(false));
    }

    /**
     * Runs a unit of work in a transaction of its own. An exception rolls it back.
     *
     * @param work asks the database only through the context it is given
     * @throws ReplayStorageException when the database fails
     */
    public <T> T inTransaction(Function<DSLContext, T> work) {
        Objects.requireNonNull(work, "work");
        transactions.readLock().lock();
        try {
            if (closed.get()) {
                throw new IllegalStateException("the database is closed");
            }
            return context.transactionResult(transaction -> work.apply(transaction.dsl()));
        } catch (DataAccessException failure) {
            throw ReplayStorageException.database("the replay catalog database operation failed", failure);
        } finally {
            transactions.readLock().unlock();
        }
    }

    /** Waits for the running transactions, then closes the connections. */
    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        try {
            if (transactions.writeLock().tryLock(CLOSE_TIMEOUT.toSeconds(), TimeUnit.SECONDS)) {
                transactions.writeLock().unlock();
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } finally {
            connections.close();
        }
    }
}
