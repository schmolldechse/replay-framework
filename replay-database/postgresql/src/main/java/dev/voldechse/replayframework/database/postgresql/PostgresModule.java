package dev.voldechse.replayframework.database.postgresql;

import com.google.inject.AbstractModule;
import com.google.inject.Provides;
import com.google.inject.Singleton;
import com.zaxxer.hikari.HikariDataSource;
import dev.voldechse.replayframework.core.metadata.MetadataRegistry;
import dev.voldechse.replayframework.core.port.LeaseRepository;
import dev.voldechse.replayframework.core.port.MetadataRepository;
import dev.voldechse.replayframework.core.port.ReplayRepository;
import dev.voldechse.replayframework.database.postgresql.catalog.JooqReplayRepository;
import dev.voldechse.replayframework.database.postgresql.connection.ConnectionPool;
import dev.voldechse.replayframework.database.postgresql.connection.ConnectionSettings;
import dev.voldechse.replayframework.database.postgresql.connection.Database;
import dev.voldechse.replayframework.database.postgresql.lease.JooqLeaseRepository;
import dev.voldechse.replayframework.database.postgresql.metadata.JooqMetadataRepository;
import dev.voldechse.replayframework.database.postgresql.migration.SchemaMigration;
import java.util.Objects;
import org.jooq.Log;
import org.jooq.tools.JooqLogger;

/** Guice module composing the internal PostgreSQL persistence graph. */
public final class PostgresModule extends AbstractModule {

    static {
        // jOOQ greets in the log as soon as one of its classes is loaded, and
        // warns about every PostgreSQL that is older than its newest one.
        JooqLogger.globalThreshold(Log.Level.ERROR);
    }

    private final ConnectionSettings settings;

    /** Creates the module with the settings of the runtime. */
    public PostgresModule(ConnectionSettings settings) {
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    @Override
    protected void configure() {
        bind(ConnectionSettings.class).toInstance(settings);
        bind(MetadataRegistry.class).asEagerSingleton();
        bind(Database.class).asEagerSingleton();
        bind(ReplayRepository.class).to(JooqReplayRepository.class).in(Singleton.class);
        bind(MetadataRepository.class).to(JooqMetadataRepository.class).in(Singleton.class);
        bind(LeaseRepository.class).to(JooqLeaseRepository.class).in(Singleton.class);
    }

    /** The connections of the running plugin. They exist only to a schema it knows. */
    @Provides
    @Singleton
    HikariDataSource connections(SchemaMigration migration) {
        migration.migrate();
        return ConnectionPool.open(settings);
    }
}
