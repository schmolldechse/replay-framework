package dev.voldechse.replayframework.database.postgresql.connection;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

/** Opens the connections of the running plugin. */
public final class ConnectionPool {

    private ConnectionPool() {
    }

    /** Opens the pool. */
    public static HikariDataSource open(ConnectionSettings settings) {
        HikariConfig hikari = new HikariConfig();
        hikari.setJdbcUrl(settings.jdbcUrl());
        // Paper plugin classloaders are isolated from DriverManager's
        // application loader; resolve the bundled JDBC driver explicitly.
        hikari.setDriverClassName("org.postgresql.Driver");
        hikari.setUsername(settings.username());
        hikari.setPassword(settings.password());
        hikari.setPoolName("replay-postgres");
        hikari.setMinimumIdle(settings.minimumIdle());
        hikari.setMaximumPoolSize(settings.maximumPoolSize());
        hikari.setConnectionTimeout(settings.connectionTimeout().toMillis());
        hikari.setValidationTimeout(settings.validationTimeout().toMillis());
        hikari.setIdleTimeout(settings.idleTimeout().toMillis());
        hikari.setMaxLifetime(settings.maxLifetime().toMillis());
        // Without these bounds a hung connection is lost to the pool for good
        // and keeps a lease renewal from ever being retried.
        hikari.addDataSourceProperty("socketTimeout", Long.toString(settings.socketTimeout().toSeconds()));
        hikari.addDataSourceProperty(
                "options", "-c statement_timeout=" + settings.statementTimeout().toMillis());
        return new HikariDataSource(hikari);
    }
}
