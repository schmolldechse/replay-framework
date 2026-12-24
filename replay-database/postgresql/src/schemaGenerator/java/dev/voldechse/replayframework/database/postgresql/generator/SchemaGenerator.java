package dev.voldechse.replayframework.database.postgresql.generator;

import dev.voldechse.replayframework.api.failure.ReplayFailureCode;
import dev.voldechse.replayframework.api.metadata.MetadataRevisionOperation;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.api.recording.ReplayCompletionReason;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import java.sql.Connection;
import java.util.List;
import java.util.stream.Stream;
import org.flywaydb.core.Flyway;
import org.jooq.codegen.GenerationTool;
import org.jooq.meta.jaxb.Configuration;
import org.jooq.meta.jaxb.Database;
import org.jooq.meta.jaxb.ForcedType;
import org.jooq.meta.jaxb.Generate;
import org.jooq.meta.jaxb.Generator;
import org.jooq.meta.jaxb.Jdbc;
import org.jooq.meta.jaxb.LambdaConverter;
import org.jooq.meta.jaxb.Logging;
import org.jooq.meta.jaxb.MatcherRule;
import org.jooq.meta.jaxb.MatcherTransformType;
import org.jooq.meta.jaxb.Matchers;
import org.jooq.meta.jaxb.MatchersEnumType;
import org.jooq.meta.jaxb.Strategy;
import org.jooq.meta.jaxb.Target;

/**
 * Applies the migrations to an empty PostgreSQL and writes a class for every
 * table it finds there. A column that the code uses and a migration changes is
 * an error of the compiler, and an enum that differs from the API ends the
 * build here.
 */
public final class SchemaGenerator {

    /** The schema of the framework. The plugin takes the name from the generated classes. */
    private static final String SCHEMA = "replay_framework";
    private static final String USER = "postgres";
    private static final String PACKAGE = "dev.voldechse.replayframework.database.postgresql";

    /** What the enums of the API are called in the database. */
    private static final List<StoredEnum> ENUMS = List.of(
            StoredEnum.of(RecordingStatus.class, "replay_status"),
            StoredEnum.of(ReplayCompletionReason.class, "replay_completion_reason"),
            StoredEnum.of(ReplayFailureCode.class, "replay_failure_code"),
            // What was recorded is no change, so no row says so.
            StoredEnum.of(MetadataRevisionOperation.class, "metadata_revision_operation",
                    MetadataRevisionOperation.RECORDED));

    /** The types that columns have in Java where PostgreSQL knows only a UUID, a time or JSON. */
    private static final List<ForcedType> COLUMNS = List.of(
            new ForcedType().withName("INSTANT").withIncludeTypes("(?i:timestamp.*)"),
            new ForcedType()
                    .withUserType("dev.voldechse.replayframework.api.document.node.Document")
                    .withConverter(PACKAGE + ".mapping.DocumentConverter")
                    .withIncludeTypes("(?i:jsonb)"),
            identifier("dev.voldechse.replayframework.api.id.ReplayId", "replay\\.id|.*\\.replay_id"),
            identifier("dev.voldechse.replayframework.storage.identity.StoreId", ".*\\.store_id"));

    private SchemaGenerator() {
    }

    /**
     * Writes the classes.
     *
     * @param arguments the directory of the migrations and the one the classes go to
     */
    public static void main(String[] arguments) throws Exception {
        try (EmbeddedPostgres server = EmbeddedPostgres.start()) {
            Flyway.configure()
                    .dataSource(server.getPostgresDatabase())
                    .schemas(SCHEMA)
                    .locations("filesystem:" + arguments[0])
                    .validateMigrationNaming(true)
                    .load()
                    .migrate();
            try (Connection connection = server.getPostgresDatabase().getConnection()) {
                for (StoredEnum stored : ENUMS) {
                    stored.requireSameConstants(connection);
                }
            }
            GenerationTool.generate(new Configuration()
                    .withLogging(Logging.WARN)
                    .withJdbc(new Jdbc()
                            .withDriver("org.postgresql.Driver")
                            .withUrl(server.getJdbcUrl(USER, USER))
                            .withUser(USER))
                    .withGenerator(new Generator()
                            .withStrategy(new Strategy().withMatchers(names()))
                            .withDatabase(new Database()
                                    .withInputSchema(SCHEMA)
                                    .withExcludes("flyway_schema_history")
                                    .withForcedTypes(Stream.concat(
                                            COLUMNS.stream(), ENUMS.stream().map(StoredEnum::forcedType)).toList()))
                            .withGenerate(new Generate().withRecords(true).withPojos(false))
                            .withTarget(new Target()
                                    .withPackageName(PACKAGE + ".schema")
                                    .withDirectory(arguments[1]))));
        }
    }

    /** Columns that hold the UUID inside a type of its own, so that IDs of different types cannot be confused. */
    private static ForcedType identifier(String type, String columns) {
        return new ForcedType()
                .withUserType(type)
                .withLambdaConverter(new LambdaConverter()
                        .withFrom(type + "::new")
                        .withTo(type + "::value"))
                .withIncludeExpression("(.*\\.)?(" + columns + ")");
    }

    /** The type replay_status becomes ReplayStatusType, so no name is that of an enum of the API. */
    private static Matchers names() {
        return new Matchers().withEnums(new MatchersEnumType().withEnumClass(new MatcherRule()
                .withTransform(MatcherTransformType.PASCAL)
                .withExpression("$0_type")));
    }
}
