package dev.voldechse.replayframework.database.postgresql;

import com.google.inject.AbstractModule;
import com.google.inject.Singleton;
import dev.voldechse.replayframework.core.metadata.MetadataRegistry;
import dev.voldechse.replayframework.core.port.LeaseRepository;
import dev.voldechse.replayframework.core.port.MetadataRepository;
import dev.voldechse.replayframework.core.port.ReplayRepository;
import dev.voldechse.replayframework.database.postgresql.catalog.JooqReplayRepository;
import dev.voldechse.replayframework.database.postgresql.connection.Database;
import dev.voldechse.replayframework.database.postgresql.lease.JooqLeaseRepository;
import dev.voldechse.replayframework.database.postgresql.metadata.JooqMetadataRepository;
import java.util.Objects;

/** Guice module composing the internal PostgreSQL persistence graph. */
public final class PostgresModule extends AbstractModule {

    private final Database database;

    /** @param database the open database, which stays with the caller to close */
    public PostgresModule(Database database) {
        this.database = Objects.requireNonNull(database, "database");
    }

    @Override
    protected void configure() {
        bind(MetadataRegistry.class).asEagerSingleton();
        bind(Database.class).toInstance(database);
        bind(ReplayRepository.class).to(JooqReplayRepository.class).in(Singleton.class);
        bind(MetadataRepository.class).to(JooqMetadataRepository.class).in(Singleton.class);
        bind(LeaseRepository.class).to(JooqLeaseRepository.class).in(Singleton.class);
    }
}
