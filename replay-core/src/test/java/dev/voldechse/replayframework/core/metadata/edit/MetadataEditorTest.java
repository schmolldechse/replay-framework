package dev.voldechse.replayframework.core.metadata.edit;

import dev.voldechse.replayframework.core.TestPlugin;
import dev.voldechse.replayframework.core.marker.MarkerRegistry;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import dev.voldechse.replayframework.api.metadata.MetadataConflictException;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.metadata.MetadataMutation;
import dev.voldechse.replayframework.api.metadata.MetadataRevisionOperation;
import dev.voldechse.replayframework.api.metadata.QueryCapabilities;
import dev.voldechse.replayframework.api.metadata.ReplayMetadata;
import dev.voldechse.replayframework.api.metadata.ReplayMetadataKey;
import dev.voldechse.replayframework.api.metadata.UnknownMetadataValue;
import dev.voldechse.replayframework.api.metadata.editor.MetadataEditorListener;
import dev.voldechse.replayframework.api.metadata.editor.MetadataEditorSession;
import dev.voldechse.replayframework.api.metadata.editor.MetadataFieldChange;
import dev.voldechse.replayframework.api.metadata.editor.MetadataProposal;
import dev.voldechse.replayframework.core.metadata.DefaultReplayMetadataService;
import dev.voldechse.replayframework.core.metadata.MetadataRegistry;
import dev.voldechse.replayframework.core.port.MetadataRepository;
import dev.voldechse.replayframework.core.remote.FakeRelay;
import dev.voldechse.replayframework.core.remote.LifetimePolicy;
import dev.voldechse.replayframework.core.remote.RelaySessions;
import dev.voldechse.replayframework.core.remote.TestBrowser;
import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import net.kyori.adventure.key.Key;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class MetadataEditorTest {

    private enum Mode {
        SOLO, TEAMS
    }

    private record Bracket(Mode mode, List<Bracket> feeders) {
    }

    private static final ReplayId REPLAY = new ReplayId(new UUID(0, 7));
    private static final URI VIEWER = URI.create("https://viewer.example/replays");
    private static final LifetimePolicy PATIENT = LifetimePolicy.withIdleTimeout(Duration.ofMinutes(30));
    private static final ReplayMetadataKey<String> ARENA = key("example:arena", String.class);
    private static final ReplayMetadataKey<Boolean> RANKED = key("example:ranked", Boolean.class);
    private static final ReplayMetadataKey<Long> SEED = key("example:seed", Long.class);
    private static final ReplayMetadataKey<Mode> MODE = key("example:mode", Mode.class);

    private final FakeRelay relay = new FakeRelay();
    private final Repository repository = new Repository();
    private final MetadataRegistry registry = new MetadataRegistry(new MarkerRegistry());
    private final DefaultReplayMetadataService metadata = new DefaultReplayMetadataService(repository, registry);
    private final RelaySessions sessions =
            new RelaySessions(Optional.of(new RelaySessions.Access(relay, VIEWER)), Runnable::run);
    private final DefaultMetadataEditorService editors = new DefaultMetadataEditorService(
            true, metadata, repository, registry, sessions, PATIENT, Runnable::run);
    private int notices;

    MetadataEditorTest() {
        for (ReplayMetadataKey<?> key : List.of(ARENA, RANKED, SEED, MODE)) {
            metadata.register(TestPlugin.enabled(), key);
        }
        Document values = Document.builder()
                .put("example:arena", "castle")
                .put("example:seed", 9_007_199_254_740_993L)
                .build();
        repository.current = new MetadataRepository.MetadataSnapshot(REPLAY, "Final", "", 0, values);
    }

    @AfterEach
    void close() {
        sessions.close();
    }

    @Test
    void aBrowserProposesAndOnlyTheConfirmationWrites() throws Exception {
        MetadataEditorSession session = start();
        assertTrue(session.link().toString()
                .startsWith("https://viewer.example/replays/edit/" + FakeRelay.SESSION + "#k="));
        TestBrowser browser = browser(session);

        JsonObject overview = browser.ask("{\"type\":\"overview\",\"request\":1}").getAsJsonObject("overview");
        assertEquals("Final", overview.get("title").getAsString());
        JsonObject mode = field(overview, "example:mode");
        assertEquals("{\"kind\":\"choice\",\"values\":[\"SOLO\",\"TEAMS\"]}", mode.get("type").toString());
        assertFalse(mode.has("value"));
        assertEquals("9007199254740993", field(overview, "example:seed").get("value").getAsString(),
                "large numbers stay exact");

        JsonObject proposal = browser.ask(propose(2, "\"title\":\"Grand final\",\"set\":{\"example:mode\":"
                + "\"\\\"TEAMS\\\"\"},\"remove\":[\"example:arena\"]")).getAsJsonObject("proposal");
        String code = proposal.get("code").getAsString();
        assertTrue(code.matches("[A-HJ-KMNP-Z2-9]{8}"), code);
        assertEquals(1, notices);
        assertEquals(0, repository.current.revision(), "a proposal writes nothing");

        browser.send("{\"type\":\"await\",\"request\":3,\"code\":\"" + code + "\"}");
        MetadataProposal held = session.proposal(code.toLowerCase()).orElseThrow();
        assertEquals(List.of(
                new MetadataFieldChange("title", Optional.of("Final"), Optional.of("Grand final")),
                new MetadataFieldChange("example:arena", Optional.of("\"castle\""), Optional.empty()),
                new MetadataFieldChange("example:mode", Optional.empty(), Optional.of("\"TEAMS\""))),
                held.changes());

        ReplayMetadata written = join(session.apply(code));

        assertEquals(1, written.revision());
        assertEquals("Grand final", written.title());
        assertEquals(Mode.TEAMS, written.value(MODE).orElseThrow());
        assertTrue(written.value(ARENA).isEmpty());
        JsonObject resolved = browser.read();
        assertEquals(3, resolved.get("request").getAsInt());
        assertEquals("APPLIED", resolved.getAsJsonObject("resolution").get("outcome").getAsString());
        assertEquals(1, resolved.getAsJsonObject("resolution").get("revision").getAsInt());
        assertTrue(session.proposal(code).isEmpty(), "a code works once");
        assertThrows(CompletionException.class, () -> join(session.apply(code)));
    }

    @Test
    void theShapeOfATreeComesDownToItsLeavesAndNamesItselfByReference() throws Exception {
        metadata.register(TestPlugin.enabled(), key("example:bracket", Bracket.class));

        JsonObject overview = browser(start()).ask("{\"type\":\"overview\",\"request\":1}").getAsJsonObject("overview");

        assertEquals("{\"kind\":\"object\",\"id\":0,\"name\":\"Bracket\",\"properties\":["
                        + "{\"name\":\"mode\",\"required\":true,\"type\":{\"kind\":\"choice\",\"values\":[\"SOLO\",\"TEAMS\"]}},"
                        + "{\"name\":\"feeders\",\"required\":false,\"type\":{\"kind\":\"list\",\"unique\":false,"
                        + "\"items\":{\"kind\":\"ref\",\"id\":0}}}]}",
                field(overview, "example:bracket").get("type").toString());
    }

    @Test
    void whatIsShownIsWhatTheCodecReads() throws Exception {
        TestBrowser browser = browser(start());

        JsonObject proposal = browser.ask(propose(1, "\"set\":{\"example:mode\":\"\\\"teams\\\"\",\"example:seed\":\"7.0\"}"))
                .getAsJsonObject("proposal");

        assertEquals("\"TEAMS\"", proposal.getAsJsonArray("changes").get(0).getAsJsonObject().get("after").getAsString());
        assertEquals("7", proposal.getAsJsonArray("changes").get(1).getAsJsonObject().get("after").getAsString());
    }

    @Test
    void aValueOfTheWrongTypeIsRefusedNotGuessed() throws Exception {
        TestBrowser browser = browser(start());

        assertRefused(browser, "\"set\":{\"example:ranked\":\"\\\"yes\\\"\"}", "expected boolean, got string");
        assertRefused(browser, "\"set\":{\"example:seed\":\"1.5\"}", "expected integer, got 1.5");
    }

    @Test
    void draftsThatCannotBeWrittenAreRefusedWithTheReason() throws Exception {
        TestBrowser browser = browser(start());

        assertRefused(browser, "\"set\":{\"example:mode\":\"\\\"DUEL\\\"\"}", "not a valid value for example:mode");
        assertRefused(browser, "\"set\":{\"example:arena\":\"castle\"}", "not valid JSON");
        assertRefused(browser, "\"title\":\"  \"", "title");
        assertRefused(browser, "\"title\":\"Final\",\"set\":{\"example:arena\":\"\\\"castle\\\"\"}",
                "nothing would change");
        JsonObject stale = browser.ask("{\"type\":\"propose\",\"request\":9,\"draft\":{\"revision\":4,"
                + "\"title\":\"x\"}}");
        assertTrue(stale.get("message").getAsString().contains("is at revision 0, not 4"));
        assertEquals(0, notices);
    }

    @Test
    void unknownKeysCanBeSetPreservedAndRemovedThroughTheEditor() throws Exception {
        Document values = Document.builder().put("gone:key", 1).build();
        MetadataRepository.MetadataSnapshot readable = repository.current;
        repository.current = new MetadataRepository.MetadataSnapshot(REPLAY, "Final", "", 0, values);
        try {
            MetadataEditorSession session = start();
            try {
                TestBrowser browser = browser(session);
                String setCode = code(browser.ask(propose(1,
                        "\"set\":{\"other:key\":\"{\\\"kept\\\":true}\"}")));
                ReplayMetadata written = join(session.apply(setCode));

                assertEquals(1, written.revision());
                assertTrue(written.value(ARENA).isEmpty());
                assertEquals(Optional.of("{\"kept\":true}"),
                        written.unknown(Key.key("other:key")).map(UnknownMetadataValue::display));
                assertEquals(Optional.of("1"),
                        written.unknown(Key.key("gone:key")).map(UnknownMetadataValue::display));

                String removeOther = code(browser.ask(
                        "{\"type\":\"propose\",\"request\":2,\"draft\":{\"revision\":1,"
                                + "\"remove\":[\"other:key\"]}}"));
                ReplayMetadata removed = join(session.apply(removeOther));

                assertEquals(2, removed.revision());
                assertTrue(removed.unknown(Key.key("other:key")).isEmpty());
                assertEquals(Optional.of("1"),
                        removed.unknown(Key.key("gone:key")).map(UnknownMetadataValue::display));

                String removeGone = code(browser.ask(
                        "{\"type\":\"propose\",\"request\":3,\"draft\":{\"revision\":2,"
                                + "\"remove\":[\"gone:key\"]}}"));
                ReplayMetadata cleared = join(session.apply(removeGone));

                assertEquals(3, cleared.revision());
                assertTrue(cleared.unknownKeys().isEmpty());
            } finally {
                session.close();
            }
        } finally {
            repository.current = readable;
        }
    }

    @Test
    void aNewerProposalAndADiscardVoidTheCode() throws Exception {
        MetadataEditorSession session = start();
        TestBrowser browser = browser(session);
        String first = code(browser.ask(propose(1, "\"title\":\"One\"")));
        browser.send("{\"type\":\"await\",\"request\":2,\"code\":\"" + first + "\"}");

        browser.send(propose(3, "\"title\":\"Two\""));
        JsonObject replaced = browser.read();
        String second = code(browser.read());

        assertEquals("REPLACED", replaced.getAsJsonObject("resolution").get("outcome").getAsString());
        assertNotEquals(first, second);
        assertTrue(session.proposal(first).isEmpty());
        assertEquals(1, notices, "notices in quick succession are held back");
        assertTrue(session.discard(second));
        assertFalse(session.discard(second));
        JsonObject known = browser.ask("{\"type\":\"await\",\"request\":4,\"code\":\"" + second + "\"}");
        assertEquals("DISCARDED", known.getAsJsonObject("resolution").get("outcome").getAsString());
        assertEquals("error", browser.ask("{\"type\":\"await\",\"request\":5,\"code\":\"NOSUCH\"}")
                .get("type").getAsString());
    }

    @Test
    void aChangeMadeMeanwhileIsNotOverwritten() throws Exception {
        MetadataEditorSession session = start();
        TestBrowser browser = browser(session);
        String code = code(browser.ask(propose(1, "\"title\":\"Mine\"")));
        browser.send("{\"type\":\"await\",\"request\":2,\"code\":\"" + code + "\"}");
        join(metadata.apply(MetadataMutation.builder(REPLAY).expectedRevision(0).title("Theirs").build()));

        CompletionException failure = assertThrows(CompletionException.class, () -> join(session.apply(code)));

        assertInstanceOf(MetadataConflictException.class, failure.getCause());
        assertEquals("Theirs", repository.current.title());
        assertEquals("CONFLICT", browser.read().getAsJsonObject("resolution").get("outcome").getAsString());
    }

    @Test
    void theHistoryComesInPagesAndMarksWhatCannotBeRead() throws Exception {
        for (long revision = 1; revision <= 60; revision++) {
            Document values = Document.builder()
                    .put(revision == 60 ? "gone:key" : "example:arena", "a" + revision)
                    .build();
            repository.revisions.add(new MetadataRepository.MetadataRevisionRow(
                    revision, Instant.EPOCH, MetadataRevisionOperation.SET,
                    new MetadataRepository.MetadataSnapshot(REPLAY, "Final", "", revision, values)));
        }
        TestBrowser browser = browser(start());

        JsonObject newest = browser.ask("{\"type\":\"history\",\"request\":1}").getAsJsonObject("history");

        assertEquals(50, newest.getAsJsonArray("revisions").size());
        JsonObject newestSnapshot = newest.getAsJsonArray("revisions").get(0).getAsJsonObject();
        assertEquals("[]", newestSnapshot.get("unreadable").toString());
        assertEquals("\"a60\"", newestSnapshot.getAsJsonObject("values").get("gone:key").getAsString());
        assertEquals(11, newest.get("next").getAsInt());
        JsonObject rest = browser.ask("{\"type\":\"history\",\"request\":2,\"before\":11}")
                .getAsJsonObject("history");
        assertEquals(10, rest.getAsJsonArray("revisions").size());
        assertFalse(rest.has("next"));
    }

    @Test
    void aReplayWithUnregisteredKeysOpensAndShowsThemAsRawJson() throws Exception {
        Document values = Document.builder().put("gone:key", 1).build();
        MetadataRepository.MetadataSnapshot readable = repository.current;
        repository.current = new MetadataRepository.MetadataSnapshot(REPLAY, "Final", "", 0, values);
        try {
            MetadataEditorSession session = start();
            try {
                JsonObject overview = browser(session).ask("{\"type\":\"overview\",\"request\":1}")
                        .getAsJsonObject("overview");
                JsonObject unknown = field(overview, "gone:key");
                assertEquals("{\"kind\":\"any\"}", unknown.get("type").toString());
                assertEquals("1", unknown.get("value").getAsString());
            } finally {
                session.close();
            }
        } finally {
            repository.current = readable;
        }
    }

    @Test
    void onlySoManyEditorsAreOpenAtOnce() {
        List<MetadataEditorSession> open = new ArrayList<>();
        for (int index = 0; index < DefaultMetadataEditorService.MAX_OPEN; index++) {
            open.add(start());
        }
        assertThrows(CompletionException.class, this::start);

        open.getFirst().close();

        start();
    }

    @Test
    void theEndOfTheSessionVoidsTheCode() throws Exception {
        MetadataEditorSession session = start();
        String code = code(browser(session).ask(propose(1, "\"title\":\"Late\"")));

        session.close();

        assertTrue(session.proposal(code).isEmpty());
        assertThrows(CompletionException.class, () -> join(session.apply(code)));
        assertEquals("Final", repository.current.title());
    }

    @Test
    void withoutTheSettingNoEditorOpens() {
        DefaultMetadataEditorService off = new DefaultMetadataEditorService(
                false, metadata, repository, registry, sessions, PATIENT, Runnable::run);

        assertFalse(off.available());
        assertThrows(CompletionException.class, () -> join(off.start(REPLAY, listener())));
    }

    private MetadataEditorSession start() {
        return join(editors.start(REPLAY, listener()));
    }

    private MetadataEditorListener listener() {
        return new MetadataEditorListener() {
            @Override
            public void browserConnected(int browsers) {
            }

            @Override
            public void changeProposed() {
                notices++;
            }
        };
    }

    private TestBrowser browser(MetadataEditorSession session) throws IOException {
        return new TestBrowser(relay, 1, "edit", session.link(), "/schema/editor.schema.json");
    }

    private static void assertRefused(TestBrowser browser, String draft, String reason) throws IOException {
        JsonObject answer = browser.ask(propose(1, draft));
        assertEquals("error", answer.get("type").getAsString(), answer.toString());
        assertTrue(answer.get("message").getAsString().contains(reason), answer.toString());
    }

    private static String propose(int request, String draft) {
        return "{\"type\":\"propose\",\"request\":" + request + ",\"draft\":{\"revision\":0," + draft + "}}";
    }

    private static String code(JsonObject answer) {
        return answer.getAsJsonObject("proposal").get("code").getAsString();
    }

    private static JsonObject field(JsonObject overview, String key) {
        return overview.getAsJsonArray("fields").asList().stream()
                .map(element -> element.getAsJsonObject())
                .filter(field -> field.get("key").getAsString().equals(key))
                .findFirst()
                .orElseThrow();
    }

    private static <T> T join(CompletionStage<T> stage) {
        return stage.toCompletableFuture().join();
    }

    private static <T> ReplayMetadataKey<T> key(String name, Class<T> type) {
        return ReplayMetadataKey.of(
                Key.key(name),
                type,
                QueryCapabilities.of(
                        QueryCapabilities.Operation.EQUALITY,
                        new QueryCapabilities.Operation[] {QueryCapabilities.Operation.EXISTENCE}));
    }

    private static final class Repository implements MetadataRepository {

        private MetadataSnapshot current;
        private final List<MetadataRevisionRow> revisions = new ArrayList<>();

        @Override
        public CompletableFuture<Optional<MetadataSnapshot>> current(ReplayId replayId) {
            return CompletableFuture.completedFuture(Optional.of(current));
        }

        @Override
        public CompletableFuture<List<MetadataRevisionRow>> history(ReplayId replayId) {
            return CompletableFuture.completedFuture(List.copyOf(revisions));
        }

        @Override
        public CompletableFuture<MetadataSnapshot> apply(MetadataWrite command) {
            current = command.nextSnapshot();
            return CompletableFuture.completedFuture(current);
        }
    }
}
