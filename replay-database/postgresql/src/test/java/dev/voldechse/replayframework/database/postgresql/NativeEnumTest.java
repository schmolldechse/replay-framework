package dev.voldechse.replayframework.database.postgresql;

import com.google.inject.Guice;
import com.google.inject.Injector;
import com.zaxxer.hikari.HikariDataSource;
import dev.voldechse.replayframework.api.failure.ReplayFailureCode;
import dev.voldechse.replayframework.api.metadata.MetadataRevisionOperation;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.api.recording.ReplayCompletionReason;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Collection;
import java.util.EnumSet;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The enums of the schema have the constants of the API. One that is missing
 * there fails only when it is first written, such as a rare failure code.
 */
class NativeEnumTest {

    @Test
    void theSchemaHasEveryConstantOfTheApi() throws SQLException {
        Injector injector = Guice.createInjector(new PostgresModule(TestDatabase.create()));
        try (HikariDataSource dataSource = injector.getInstance(HikariDataSource.class);
                Connection connection = dataSource.getConnection()) {
            assertEquals(names(EnumSet.allOf(RecordingStatus.class)), labels(connection, "replay_status"));
            assertEquals(names(EnumSet.allOf(ReplayCompletionReason.class)),
                    labels(connection, "replay_completion_reason"));
            assertEquals(names(EnumSet.allOf(ReplayFailureCode.class)), labels(connection, "replay_failure_code"));
            // What the recording wrote is no change, so it has no row.
            assertEquals(names(EnumSet.complementOf(EnumSet.of(MetadataRevisionOperation.RECORDED))),
                    labels(connection, "replay_metadata_revision_operation"));
        } finally {
            injector.getInstance(HibernateSessionFactory.class).close();
        }
    }

    private static Set<String> names(Collection<? extends Enum<?>> constants) {
        return constants.stream().map(Enum::name).collect(Collectors.toCollection(TreeSet::new));
    }

    private static Set<String> labels(Connection connection, String type) throws SQLException {
        try (Statement statement = connection.createStatement();
                ResultSet result = statement.executeQuery("select unnest(enum_range(null::" + type + "))::text")) {
            Set<String> labels = new TreeSet<>();
            while (result.next()) {
                labels.add(result.getString(1));
            }
            return labels;
        }
    }
}
