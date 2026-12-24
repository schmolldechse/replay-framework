package dev.voldechse.replayframework.database.postgresql.connection;

import java.time.Duration;
import java.util.Objects;

/**
 * Where the database is, and what a connection of the running plugin may cost.
 *
 * @param socketTimeout ends a call the server does not answer
 * @param statementTimeout makes the server stop a statement, migrations are exempt
 */
public record ConnectionSettings(
        String jdbcUrl,
        String username,
        String password,
        int minimumIdle,
        int maximumPoolSize,
        Duration connectionTimeout,
        Duration validationTimeout,
        Duration idleTimeout,
        Duration maxLifetime,
        Duration socketTimeout,
        Duration statementTimeout) {

    /** Validates the settings before a connection is opened. */
    public ConnectionSettings {
        requireNonBlank(jdbcUrl, "jdbcUrl");
        if (!jdbcUrl.startsWith("jdbc:postgresql:")) {
            throw new IllegalArgumentException("jdbcUrl must use the PostgreSQL JDBC scheme");
        }
        requireNonBlank(username, "username");
        requireNonBlank(password, "password");
        if (minimumIdle < 0) {
            throw new IllegalArgumentException("minimumIdle must not be negative");
        }
        if (maximumPoolSize <= 0 || minimumIdle > maximumPoolSize) {
            throw new IllegalArgumentException("maximumPoolSize must be positive and not below minimumIdle");
        }
        requirePositive(connectionTimeout, "connectionTimeout");
        requirePositive(validationTimeout, "validationTimeout");
        requirePositive(idleTimeout, "idleTimeout");
        requirePositive(maxLifetime, "maxLifetime");
        requirePositive(socketTimeout, "socketTimeout");
        requirePositive(statementTimeout, "statementTimeout");
    }

    /** Without the password, for logs and reports. */
    @Override
    public String toString() {
        return "ConnectionSettings[jdbcUrl=" + jdbcUrl + ", username=" + username + ", password=<redacted>"
                + ", maximumPoolSize=" + maximumPoolSize + ", statementTimeout=" + statementTimeout + ']';
    }

    private static void requireNonBlank(String value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }

    private static void requirePositive(Duration value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException(name + " must be positive");
        }
    }
}
