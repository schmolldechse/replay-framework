package dev.voldechse.replayframework.database.postgresql.migration;

import com.google.inject.Inject;
import dev.voldechse.replayframework.database.postgresql.connection.ConnectionSettings;
import dev.voldechse.replayframework.database.postgresql.schema.ReplayFramework;
import java.math.BigInteger;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationState;

/**
 * Brings the schema to the version of this plugin before anything uses it.
 *
 * <p>Servers that share a database are updated one after the other, so older
 * and newer plugins use it at the same time. These rules make that safe:</p>
 * <ul>
 *   <li>A released migration never changes; a change is a new one.</li>
 *   <li>The version of a migration begins with the major version of the plugin
 *       that brings it: {@code V1.3__what_it_does.sql}.</li>
 *   <li>Within a major version, migrations only add. Older servers work on.</li>
 *   <li>A server older than the major version of the database does not start.</li>
 * </ul>
 */
public final class SchemaMigration {

    private static final String MIGRATIONS = "classpath:db/migration";

    /** SQL that Flyway runs by its name; {@code afterConnect.sql} sets what a migration may take. */
    private static final String CALLBACKS = "classpath:db/callback";

    /** How long a server waits for another one that migrates; Flyway asks once a second. */
    private static final Duration WAIT_FOR_OTHERS = Duration.ofMinutes(30);

    private final ConnectionSettings settings;
    private final String[] locations;

    /** Uses the migrations of the plugin. */
    @Inject
    public SchemaMigration(ConnectionSettings settings) {
        this(settings, List.of(MIGRATIONS));
    }

    /** Uses migrations from other places, as a test of a later version does. */
    SchemaMigration(ConnectionSettings settings, List<String> locations) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.locations = locations.toArray(String[]::new);
    }

    /**
     * Applies what the database does not have yet, on a connection of its own.
     *
     * @throws IllegalStateException when the database belongs to a newer major version
     */
    public void migrate() {
        Flyway flyway = Flyway.configure(SchemaMigration.class.getClassLoader())
                .dataSource(settings.jdbcUrl(), settings.username(), settings.password())
                .schemas(ReplayFramework.REPLAY_FRAMEWORK.getName())
                .locations(locations)
                .callbackLocations(CALLBACKS)
                .failOnMissingLocations(true)
                .validateMigrationNaming(true)
                .lockRetryCount(Math.toIntExact(WAIT_FOR_OTHERS.toSeconds()))
                .load();
        refuseNewerDatabase(flyway.info().all());
        flyway.migrate();
    }

    private static void refuseNewerDatabase(MigrationInfo[] migrations) {
        // A migration the database has and this plugin does not know was applied by a newer one.
        Map<Boolean, BigInteger> newest = Arrays.stream(migrations)
                .filter(MigrationInfo::isVersioned)
                .collect(Collectors.partitioningBy(
                        migration -> migration.getState() == MigrationState.FUTURE_SUCCESS,
                        Collectors.mapping(migration -> migration.getVersion().getMajor(),
                                Collectors.reducing(BigInteger.ZERO, BigInteger::max))));
        if (newest.get(true).compareTo(newest.get(false)) > 0) {
            throw new IllegalStateException(
                    "the database belongs to version %s of the plugin, this is version %s: update this server"
                            .formatted(newest.get(true), newest.get(false)));
        }
    }
}
