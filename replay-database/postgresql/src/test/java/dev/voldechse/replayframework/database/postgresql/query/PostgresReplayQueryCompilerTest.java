package dev.voldechse.replayframework.database.postgresql.query;

import dev.voldechse.replayframework.database.postgresql.TestPlugin;
import dev.voldechse.replayframework.core.marker.MarkerRegistry;
import dev.voldechse.replayframework.api.document.format.json.JsonFormat;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.node.StringNode;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.metadata.QueryCapabilities;
import dev.voldechse.replayframework.api.metadata.ReplayMetadataKey;
import dev.voldechse.replayframework.api.query.MetadataPredicate;
import dev.voldechse.replayframework.api.query.ReplayQuery;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.api.replay.ReplayStorageBackend;
import dev.voldechse.replayframework.core.metadata.MetadataRegistry;
import dev.voldechse.replayframework.core.port.ReplayRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

import net.kyori.adventure.key.Key;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PostgresReplayQueryCompilerTest {

    @Test
    void compilesEqualityAsBoundJsonbContainmentParameter() {
        ReplayMetadataKey<String> arenaKey = arenaKey();
        MetadataRegistry registry = new MetadataRegistry(new MarkerRegistry());
        registry.register(TestPlugin.enabled(), arenaKey);
        PostgresReplayQueryCompiler compiler = new PostgresReplayQueryCompiler(registry);

        PostgresReplayQueryCompiler.CompiledQuery compiled = compiler.compile(
                ReplayQuery.builder()
                        .where(arenaKey, MetadataPredicate.equalTo("castle"))
                        .build());

        assertEquals(" AND r.metadata @> cast(:metadata_value_0 as jsonb)", compiled.whereClause());
        assertEquals(1, compiled.parameters().size());
        PostgresReplayQueryCompiler.Parameter parameter = compiled.parameters().get(0);
        assertEquals(PostgresReplayQueryCompiler.ParameterKind.JSONB, parameter.kind());
        Document object = assertInstanceOf(Document.class, parameter.value());
        assertEquals(StringNode.of("castle"), object.node("example:arena").orElseThrow());
    }

    @Test
    void rejectsMetadataQueryForUnregisteredKey() {
        ReplayMetadataKey<String> arenaKey = arenaKey();
        PostgresReplayQueryCompiler compiler = new PostgresReplayQueryCompiler(
                new MetadataRegistry(new MarkerRegistry()));

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> compiler.compile(ReplayQuery.builder()
                        .where(arenaKey, MetadataPredicate.equalTo("castle"))
                        .build()));

        assertTrue(exception.getMessage().contains("example:arena"));
    }

    @Test
    void compilesFixedSortCursorWithTypedInstantParameter() {
        MetadataRegistry registry = new MetadataRegistry(new MarkerRegistry());
        PostgresReplayQueryCompiler compiler = new PostgresReplayQueryCompiler(registry);
        ReplayQuery firstPage = ReplayQuery.builder()
                .orderBy(ReplayQuery.SortField.CREATED_AT, ReplayQuery.SortDirection.DESCENDING)
                .build();
        ReplayRepository.ReplayRow row = row(Instant.parse("2026-08-24T12:00:00Z"));

        String cursor = compiler.encodeCursor(firstPage, row);
        PostgresReplayQueryCompiler.CompiledQuery nextPage = compiler.compile(
                ReplayQuery.builder()
                        .orderBy(ReplayQuery.SortField.CREATED_AT,
                                ReplayQuery.SortDirection.DESCENDING)
                        .cursor(cursor)
                        .build());

        assertTrue(nextPage.whereClause().contains(":cursor_0"));
        PostgresReplayQueryCompiler.Parameter cursorParameter = nextPage.parameters().stream()
                .filter(parameter -> parameter.name().equals("cursor_0"))
                .findFirst()
                .orElseThrow();
        assertEquals(PostgresReplayQueryCompiler.ParameterKind.INSTANT, cursorParameter.kind());
        assertEquals(Instant.parse("2026-08-24T12:00:00Z"), cursorParameter.value());
    }

    @Test
    void cursorsKeepTheirFormerBytes() {
        PostgresReplayQueryCompiler compiler = new PostgresReplayQueryCompiler(new MetadataRegistry(new MarkerRegistry()));
        ReplayRepository.ReplayRow row = row(Instant.parse("2026-08-24T12:00:00Z"));
        ReplayQuery query = ReplayQuery.builder()
                .orderBy(ReplayQuery.SortField.TITLE, ReplayQuery.SortDirection.ASCENDING)
                .orderBy(ReplayQuery.SortField.DURATION, ReplayQuery.SortDirection.DESCENDING)
                .build();

        String cursor = compiler.encodeCursor(query, row);

        // as Gson wrote it before the document kit
        assertEquals("{\"version\":1,\"sort\":[\"TITLE:ASCENDING\",\"DURATION:DESCENDING\"],"
                        + "\"values\":[{\"missing\":false,\"value\":\"title\"},{\"missing\":false,\"value\":0}],"
                        + "\"id\":\"" + row.replayId().value() + "\"}",
                new String(java.util.Base64.getUrlDecoder().decode(cursor), java.nio.charset.StandardCharsets.UTF_8));
    }

    @Test
    void compilesMissingMetadataSortCursorWithNullsLastPredicate() {
        ReplayMetadataKey<String> arenaKey = arenaKey();
        MetadataRegistry registry = new MetadataRegistry(new MarkerRegistry());
        registry.register(TestPlugin.enabled(), arenaKey);
        PostgresReplayQueryCompiler compiler = new PostgresReplayQueryCompiler(registry);
        ReplayQuery firstPage = ReplayQuery.builder()
                .orderBy(arenaKey, ReplayQuery.SortDirection.ASCENDING)
                .build();

        String cursor = compiler.encodeCursor(firstPage, row(Instant.parse("2026-08-24T12:00:00Z")));
        PostgresReplayQueryCompiler.CompiledQuery nextPage = compiler.compile(
                ReplayQuery.builder()
                        .orderBy(arenaKey, ReplayQuery.SortDirection.ASCENDING)
                        .cursor(cursor)
                        .build());

        assertTrue(nextPage.whereClause().contains("IS NULL"));
        assertTrue(nextPage.whereClause().contains("sort_key_0"));
    }

    record Team(String name, Set<String> members) {
    }

    record Match(String mode, List<Team> teams) {
    }

    @Test
    void compilesContainmentOfAPartialTree() {
        ReplayMetadataKey<Match> matchKey = ReplayMetadataKey.of(
                Key.key("example:match"), Match.class,
                QueryCapabilities.of(QueryCapabilities.Operation.CONTAINMENT));
        MetadataRegistry registry = new MetadataRegistry(new MarkerRegistry());
        registry.register(TestPlugin.enabled(), matchKey);
        PostgresReplayQueryCompiler compiler = new PostgresReplayQueryCompiler(registry);

        PostgresReplayQueryCompiler.CompiledQuery compiled = compiler.compile(ReplayQuery.builder()
                .where(matchKey, MetadataPredicate.contains(new Match(null, List.of(new Team(null, Set.of("alex"))))))
                .build());

        assertEquals(" AND r.metadata @> cast(:metadata_value_0 as jsonb)", compiled.whereClause());
        assertEquals(JsonFormat.standard().read("{\"example:match\":{\"teams\":[{\"members\":[\"alex\"]}]}}"),
                compiled.parameters().get(0).value());
    }

    private static ReplayMetadataKey<String> arenaKey() {
        return ReplayMetadataKey.of(
                Key.key("example:arena"),
                String.class,
                QueryCapabilities.of(
                        QueryCapabilities.Operation.EQUALITY,
                        new QueryCapabilities.Operation[]{
                                QueryCapabilities.Operation.EXISTENCE,
                                QueryCapabilities.Operation.ORDERING}));
    }

    private static ReplayRepository.ReplayRow row(Instant createdAt) {
        return new ReplayRepository.ReplayRow(
                ReplayId.random(),
                "title",
                "description",
                RecordingStatus.AVAILABLE,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                "paper-26_2",
                774,
                1,
                1,
                ReplayStorageBackend.LOCAL,
                "test/replay",
                0,
                0,
                0,
                0,
                0,
                Optional.empty(),
                createdAt,
                Optional.empty(),
                Optional.of(createdAt),
                Document.empty(),
                0,
                0);
    }
}
