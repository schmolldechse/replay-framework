package dev.voldechse.replayframework.core.remote;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.node.StringNode;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.remote.RemoteSession;
import dev.voldechse.replayframework.api.remote.RemoteSessionEnd;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class RelaySessionTest {

    private static final ReplayId REPLAY = new ReplayId(new UUID(0, 7));
    private static final URI VIEWER = URI.create("https://viewer.example/replays");
    private static final LifetimePolicy PATIENT = LifetimePolicy.withIdleTimeout(Duration.ofMinutes(30));
    private static final Duration SOON = Duration.ofMillis(60);
    private static final String ECHO = "{\"type\":\"echo\",\"request\":1}";

    private final FakeRelay relay = new FakeRelay();
    private final Echo protocol = new Echo();
    private final List<Integer> announced = new ArrayList<>();
    private final RelaySessions sessions =
            new RelaySessions(Optional.of(new RelaySessions.Access(relay, VIEWER)), Runnable::run);

    @AfterEach
    void close() {
        sessions.close();
    }

    @Test
    void aBrowserWithTheKeyOfTheLinkIsAnswered() throws Exception {
        RemoteSession session = start(PATIENT);
        String link = session.link().toString();
        assertTrue(link.startsWith("https://viewer.example/replays/edit#k="), link);
        assertFalse(link.contains(relay.address), "who sees only the address at the relay has no key");
        assertEquals(SecureChannel.address(Base64.getUrlDecoder().decode(link.substring(link.indexOf("#k=") + 3))),
                relay.address);
        assertFalse(session.toString().contains("#k="));

        TestBrowser browser = browser(session);
        assertEquals(List.of(), announced, "reaching the session proves nothing");

        JsonObject answer = browser.ask(ECHO);
        assertEquals(1, answer.get("request").getAsInt());
        assertEquals("echo", answer.get("said").getAsString());
        assertEquals(List.of(1), announced);
        assertEquals(1, protocol.delivered);

        session.close();
        assertEquals("STOPPED", browser.read().get("reason").getAsString());
        assertEquals(new RemoteSessionEnd(RemoteSessionEnd.Reason.STOPPED, 1), ended(session));
        assertTrue(protocol.closed);
        assertTrue(relay.connection.closed);
    }

    @Test
    void onlyWhatTheProtocolSaysAboutARequestReachesTheBrowser() throws Exception {
        TestBrowser browser = browser(start(PATIENT));

        protocol.failure = new IllegalArgumentException("there is no such thing");
        assertEquals("there is no such thing", browser.ask(ECHO).get("message").getAsString());

        protocol.failure = new UncheckedIOException(new IOException("C:/server/secret"));
        assertEquals("see the server log", browser.ask(ECHO).get("message").getAsString());
        assertEquals(0, protocol.delivered);
    }

    @Test
    void aRequestTheProtocolDoesNotKnowClosesTheBrowser() throws Exception {
        browser(start(PATIENT)).send("{\"type\":\"delete\",\"request\":1}");

        assertEquals(List.of(1), relay.connection.disconnected);
        assertEquals(List.of(), announced);
    }

    @Test
    void aBrowserWithoutTheKeyIsClosedAndNotAnnounced() throws Exception {
        RemoteSession session = start(PATIENT);
        URI guessed = URI.create(session.link().toString().replaceAll("k=.*", "k=" + "A".repeat(43)));

        new TestBrowser(relay, 1, "echo", guessed).send(ECHO);

        assertEquals(List.of(1), relay.connection.disconnected);
        assertEquals(List.of(), announced);
    }

    @Test
    void theKeysOfOneProtocolFitNoOther() throws Exception {
        RemoteSession session = start(PATIENT);

        new TestBrowser(relay, 1, "inspect", session.link()).send(ECHO);

        assertEquals(List.of(1), relay.connection.disconnected);
    }

    @Test
    void aFrameCannotBeSentTwice() throws Exception {
        byte[] frame = browser(start(PATIENT)).seal(ECHO);

        relay.events.received(1, frame);
        relay.events.received(1, frame);

        assertEquals(List.of(1), relay.connection.disconnected);
    }

    @Test
    void aSessionNobodyOpensEnds() throws Exception {
        RemoteSession session = start(new LifetimePolicy(SOON, SOON, SOON));
        relay.events.joined(1);

        assertEquals(RemoteSessionEnd.Reason.NO_BROWSER, ended(session).reason());
    }

    @Test
    void aSessionEndsAfterItsLastBrowser() throws Exception {
        RemoteSession session = start(new LifetimePolicy(Duration.ofMinutes(1), SOON, Duration.ofMinutes(1)));
        browser(session).ask(ECHO);

        relay.events.left(1);

        assertEquals(RemoteSessionEnd.Reason.BROWSERS_GONE, ended(session).reason());
    }

    @Test
    void aSessionWithIdleBrowsersEnds() throws Exception {
        RemoteSession session = start(new LifetimePolicy(Duration.ofMinutes(1), Duration.ofMinutes(1), SOON));
        TestBrowser browser = browser(session);
        browser.ask(ECHO);

        assertEquals("IDLE", browser.read().get("reason").getAsString());
        assertEquals(RemoteSessionEnd.Reason.IDLE, ended(session).reason());
    }

    @Test
    void aSessionEndsWithItsRelayAndWithTheServer() throws Exception {
        RemoteSession lost = start(PATIENT);
        relay.events.lost();
        assertEquals(RemoteSessionEnd.Reason.RELAY_LOST, ended(lost).reason());

        RemoteSession open = start(PATIENT);
        sessions.close();
        assertEquals(RemoteSessionEnd.Reason.SHUTDOWN, ended(open).reason());
        assertTrue(relay.closed);
        assertThrows(Exception.class, () -> start(PATIENT));
    }

    @Test
    void theSessionsOfADeletedReplayEndAndTellTheirBrowsers() throws Exception {
        RemoteSession session = start(PATIENT);
        TestBrowser browser = browser(session);
        browser.ask(ECHO);
        assertEquals(Set.of(REPLAY), sessions.replays());

        sessions.drop(ReplayId.random());
        assertEquals(Set.of(REPLAY), sessions.replays());
        sessions.drop(REPLAY);

        assertEquals("REPLAY_DELETED", browser.read().get("reason").getAsString());
        assertEquals(RemoteSessionEnd.Reason.REPLAY_DELETED, ended(session).reason());
        assertEquals(Set.of(), sessions.replays());
        assertTrue(protocol.closed);
    }

    @Test
    void anUnreachableRelayClosesTheProtocol() {
        relay.refuse = true;

        assertThrows(Exception.class, () -> start(PATIENT));

        assertTrue(protocol.closed);
    }

    @Test
    void withoutARelayNoSessionStarts() {
        try (RelaySessions none = new RelaySessions(Optional.empty(), Runnable::run)) {
            assertFalse(none.available());
            assertThrows(Exception.class,
                    () -> none.open(REPLAY, protocol, PATIENT, announced::add).toCompletableFuture().join());
            assertTrue(protocol.closed);
        }
    }

    @Test
    void theRelayAddressBecomesAWebSocketAddress() {
        assertEquals(URI.create("wss://viewer.example/replays/relay/host"),
                WebSocketRelayConnector.hostAddress(URI.create("https://viewer.example/replays/")));
        assertEquals(URI.create("ws://viewer:8080/relay/host"),
                WebSocketRelayConnector.hostAddress(URI.create("http://viewer:8080")));
        assertThrows(IllegalArgumentException.class,
                () -> WebSocketRelayConnector.hostAddress(URI.create("ftp://viewer")));
    }

    /** Messages both implementations of the channel must read, so that they cannot drift apart. */
    @Test
    void opensTheMessagesTheViewerKnows() throws Exception {
        JsonObject vectors = vectors();
        Base64.Decoder base64 = Base64.getDecoder();
        for (SecureChannel.Role reader : SecureChannel.Role.values()) {
            SecureChannel channel = SecureChannel.create(
                    "inspect",
                    base64.decode(vectors.get("key").getAsString()),
                    base64.decode(vectors.get("browserSalt").getAsString()),
                    base64.decode(vectors.get("serverSalt").getAsString()),
                    reader, 1024);
            JsonObject vector = vectors.getAsJsonObject(
                    reader == SecureChannel.Role.SERVER ? "toServer" : "toBrowser");
            assertEquals(vector.get("text").getAsString(),
                    channel.open(base64.decode(vector.get("frame").getAsString())));
        }
        assertArrayEquals(new byte[] {1, 1, 9},
                Arrays.copyOf(SecureChannel.saltFrame(SecureChannel.HELLO, new byte[] {9}), 3));
    }

    @Test
    void opensAndProvesWhatTheViewerAndTheRelayExpect() throws Exception {
        JsonObject vectors = vectors();
        String address = vectors.get("address").getAsString();
        assertEquals(address, SecureChannel.address(Base64.getDecoder().decode(vectors.get("key").getAsString())));

        JsonObject proof = vectors.getAsJsonObject("proof");
        assertEquals(proof.get("value").getAsString(), WebSocketRelayConnector.proof(
                proof.get("token").getAsString(), proof.get("nonce").getAsString(), address));
    }

    private JsonObject vectors() throws IOException {
        try (InputStream input = getClass().getResourceAsStream("/session-vectors.json")) {
            return JsonParser.parseString(new String(input.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    private RemoteSession start(LifetimePolicy lifetime) {
        return sessions.open(REPLAY, protocol, lifetime, announced::add).toCompletableFuture().join();
    }

    private TestBrowser browser(RemoteSession session) throws IOException {
        return new TestBrowser(relay, 1, "echo", session.link());
    }

    private static RemoteSessionEnd ended(RemoteSession session) throws Exception {
        return session.ended().toCompletableFuture().get(5, TimeUnit.SECONDS);
    }

    /** The smallest protocol: it knows one request. */
    private static final class Echo implements SessionProtocol {

        private RuntimeException failure;
        private int delivered;
        private boolean closed;

        @Override
        public String route() {
            return "edit";
        }

        @Override
        public String purpose() {
            return "echo";
        }

        @Override
        public Query read(String type, Document request) throws IOException {
            if (!type.equals("echo")) {
                throw new IOException("unknown request: " + type);
            }
            return () -> failure != null
                    ? CompletableFuture.failedFuture(failure)
                    : CompletableFuture.completedFuture(
                            new Reply("echo", "said", StringNode.of(type), () -> delivered++));
        }

        @Override
        public String failureMessage() {
            return "see the server log";
        }

        @Override
        public void close() {
            closed = true;
        }
    }
}
