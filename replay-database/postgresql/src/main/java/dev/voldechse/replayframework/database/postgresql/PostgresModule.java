package dev.voldechse.replayframework.database.postgresql;

import com.google.inject.AbstractModule;
import com.google.inject.Provides;
import com.google.inject.Singleton;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import dev.voldechse.replayframework.core.metadata.MetadataRegistry;
import dev.voldechse.replayframework.core.port.LeaseRepository;
import dev.voldechse.replayframework.core.port.MetadataRepository;
import dev.voldechse.replayframework.core.port.ReplayRepository;
import dev.voldechse.replayframework.database.postgresql.repository.HibernateLeaseRepository;
import dev.voldechse.replayframework.database.postgresql.repository.HibernateMetadataRepository;
import dev.voldechse.replayframework.database.postgresql.repository.HibernateReplayRepository;
import dev.voldechse.replayframework.database.postgresql.query.PostgresReplayQueryCompiler;
import java.time.Duration;
import java.util.Objects;

/** Guice module composing the internal PostgreSQL persistence graph. */
public final class PostgresModule extends AbstractModule {
    private final Configuration configuration;

    /**
     * Creates the module with runtime-owned configuration.
     *
     * @param configuration validated PostgreSQL settings
     */
    public PostgresModule(Configuration configuration) {
        this.configuration = Objects.requireNonNull(configuration, "configuration");
    }

    @Override
    protected void configure() {
        bind(Configuration.class).toInstance(configuration);
        bind(MetadataRegistry.class).asEagerSingleton();
        bind(PostgresReplayQueryCompiler.class).in(Singleton.class);
        bind(HibernateSessionFactory.class).asEagerSingleton();
        bind(ReplayRepository.class).to(HibernateReplayRepository.class).in(Singleton.class);
        bind(MetadataRepository.class).to(HibernateMetadataRepository.class).in(Singleton.class);
        bind(LeaseRepository.class).to(HibernateLeaseRepository.class).in(Singleton.class);
    }

    /** Creates the one Hikari pool used by the Hibernate SessionFactory. */
    @Provides
    @Singleton
    HikariDataSource provideDataSource(Configuration settings) {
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

    /** Immutable internal configuration for the PostgreSQL module. */
    public record Configuration(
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

        /** Validates configuration before Hikari is created. */
        public Configuration {
            requireNonBlank(jdbcUrl, "jdbcUrl");
            if (!jdbcUrl.startsWith("jdbc:postgresql:")) {
                throw new IllegalArgumentException("jdbcUrl must use the PostgreSQL JDBC scheme");
            }
            requireNonBlank(username, "username");
            requireNonBlank(password, "password");
            if (minimumIdle < 0) {
                throw new IllegalArgumentException("minimumIdle must not be negative");
            }
            if (maximumPoolSize <= 0) {
                throw new IllegalArgumentException("maximumPoolSize must be positive");
            }
            if (minimumIdle > maximumPoolSize) {
                throw new IllegalArgumentException("minimumIdle must not exceed maximumPoolSize");
            }
            requirePositive(connectionTimeout, "connectionTimeout");
            requirePositive(validationTimeout, "validationTimeout");
            requirePositive(idleTimeout, "idleTimeout");
            requirePositive(maxLifetime, "maxLifetime");
            requirePositive(socketTimeout, "socketTimeout");
            requirePositive(statementTimeout, "statementTimeout");
        }

        /** Prevents credentials from appearing in diagnostics produced for this configuration. */
        @Override
        public String toString() {
            return "Configuration["
                    + "jdbcUrl=" + jdbcUrl
                    + ", username=" + username
                    + ", password=<redacted>"
                    + ", minimumIdle=" + minimumIdle
                    + ", maximumPoolSize=" + maximumPoolSize
                    + ", connectionTimeout=" + connectionTimeout
                    + ", validationTimeout=" + validationTimeout
                    + ", idleTimeout=" + idleTimeout
                    + ", maxLifetime=" + maxLifetime
                    + ", socketTimeout=" + socketTimeout
                    + ", statementTimeout=" + statementTimeout
                    + ']';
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
}
