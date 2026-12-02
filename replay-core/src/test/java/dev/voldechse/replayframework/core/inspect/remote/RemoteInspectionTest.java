package dev.voldechse.replayframework.core.inspect.remote;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.networknt.schema.InputFormat;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import dev.voldechse.replayframework.api.diagnostics.inspect.InspectionOverview;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketDetail;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketField;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketInspection;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketInspectionService;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketPage;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketQuery;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketRef;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketSummary;
import dev.voldechse.replayframework.api.diagnostics.inspect.remote.RemoteInspectionEnd;
import dev.voldechse.replayframework.api.diagnostics.inspect.remote.RemoteInspectionSession;
import dev.voldechse.replayframework.api.id.ReplayId;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class RemoteInspectionTest {

    private static final ReplayId REPLAY = new ReplayId(new UUID(0, 7));
    private static final String SESSION = "abcdefghijklmnopqrstuv";
    private static final URI VIEWER = URI.create("https://viewer.example/replays");
    private static final LifetimePolicy PATIENT = LifetimePolicy.withIdleTimeout(Duration.ofMinutes(30));
    private static final Duration SOON = Duration.ofMillis(60);

    private final FakeRelay relay = new FakeRelay();
    private final FakeInspection inspection = new FakeInspection();
    private final List<Integer> announced = new ArrayList<>();
    private DefaultRemoteInspectionService service;

    @AfterEach
    void close() {
        if (service != null) {
            service.close();
        }
    }

    @Test
    void aBrowserWithTheKeyOfTheLinkReadsThePackets() throws Exception {
        RemoteInspectionSession session = start(PATIENT);
        assertTrue(session.link().toString().startsWith("https://viewer.example/replays/#/i/" + SESSION + "?k="));
        assertFalse(session.toString().contains("?k="));

        Browser browser = new Browser(1, session);
        assertEquals(List.of(), announced, "reaching the session proves nothing");

        JsonObject overview = browser.ask("{\"type\":\"overview\",\"request\":1}");
        assertEquals(REPLAY.value().toString(), overview.getAsJsonObject("overview").get("replayId").getAsString());
        assertEquals(List.of(1), announced);

        JsonObject page = browser.ask("{\"type\":\"packets\",\"request\":2,\"query\":{\"track\":0,\"packetIds\":[5],"
                + "\"resumeAt\":{\"track\":0,\"segment\":1,\"frame\":2}}}");
        assertEquals(1, page.getAsJsonObject("page").getAsJsonArray("packets").size());
        assertEquals(new PacketQuery(0, 0, Long.MAX_VALUE, Set.of(5), Optional.of(new PacketRef(0, 1, 2)), 100),
                inspection.query);

        JsonObject detail = browser.ask("{\"type\":\"packet\",\"request\":3,"
                + "\"ref\":{\"track\":0,\"segment\":0,\"frame\":0}}");
        assertEquals("AQI=", detail.getAsJsonObject("packet").get("payload").getAsString());

        session.close();
        assertEquals("STOPPED", browser.read().get("reason").getAsString());
        assertEquals(new RemoteInspectionEnd(RemoteInspectionEnd.Reason.STOPPED, 1, 1), ended(session));
        assertTrue(inspection.closed);
        assertTrue(relay.connection.closed);
    }

    @Test
    void onlyWhatTheInspectionSaysAboutAQueryReachesTheBrowser() throws Exception {
        Browser browser = new Browser(1, start(PATIENT));

        inspection.failure = new IllegalArgumentException("there is no such packet");
        assertEquals("there is no such packet", browser.ask(packet(1)).get("message").getAsString());

        inspection.failure = new UncheckedIOException(new IOException("C:/server/secret"));
        assertEquals("the packets cannot be read; see the server log",
                browser.ask(packet(2)).get("message").getAsString());
    }

    @Test
    void aBrowserWithoutTheKeyIsClosedAndNotAnnounced() throws Exception {
        RemoteInspectionSession session = start(PATIENT);
        Browser stranger = new Browser(1, session.link().toString().replaceAll("k=.*", "k=" + "A".repeat(43)), SESSION);

        stranger.send("{\"type\":\"overview\",\"request\":1}");

        assertEquals(List.of(1), relay.connection.disconnected);
        assertEquals(List.of(), announced);
    }

    @Test
    void aFrameCannotBeSentTwice() throws Exception {
        Browser browser = new Browser(1, start(PATIENT));
        byte[] frame = browser.seal("{\"type\":\"overview\",\"request\":1}");

        relay.events.received(1, frame);
        relay.events.received(1, frame);

        assertEquals(List.of(1), relay.connection.disconnected);
    }

    @Test
    void aSessionNobodyOpensEnds() throws Exception {
        RemoteInspectionSession session = start(new LifetimePolicy(SOON, SOON, SOON));
        relay.events.joined(1);

        assertEquals(RemoteInspectionEnd.Reason.NO_BROWSER, ended(session).reason());
    }

    @Test
    void aSessionEndsAfterItsLastBrowser() throws Exception {
        RemoteInspectionSession session = start(
                new LifetimePolicy(Duration.ofMinutes(1), SOON, Duration.ofMinutes(1)));
        Browser browser = new Browser(1, session);
        browser.ask("{\"type\":\"overview\",\"request\":1}");

        relay.events.left(1);

        assertEquals(RemoteInspectionEnd.Reason.BROWSERS_GONE, ended(session).reason());
    }

    @Test
    void aSessionWithIdleBrowsersEnds() throws Exception {
        RemoteInspectionSession session = start(
                new LifetimePolicy(Duration.ofMinutes(1), Duration.ofMinutes(1), SOON));
        Browser browser = new Browser(1, session);
        browser.ask("{\"type\":\"overview\",\"request\":1}");

        assertEquals("IDLE", browser.read().get("reason").getAsString());
        assertEquals(RemoteInspectionEnd.Reason.IDLE, ended(session).reason());
    }

    @Test
    void aSessionEndsWithItsRelayAndWithTheServer() throws Exception {
        RemoteInspectionSession lost = start(PATIENT);
        relay.events.lost();
        assertEquals(RemoteInspectionEnd.Reason.RELAY_LOST, ended(lost).reason());

        RemoteInspectionSession open = service.start(REPLAY, announced::add).toCompletableFuture().join();
        service.close();
        assertEquals(RemoteInspectionEnd.Reason.SHUTDOWN, ended(open).reason());
    }

    @Test
    void anUnreachableRelayClosesTheInspection() {
        relay.refuse = true;
        service = service(PATIENT);

        assertThrows(Exception.class,
                () -> service.start(REPLAY, announced::add).toCompletableFuture().join());

        assertTrue(inspection.closed);
    }

    @Test
    void withoutARelayNoSessionStarts() {
        service = new DefaultRemoteInspectionService(inspections(), Optional.empty(), Runnable::run);

        assertFalse(service.available());
        assertThrows(Exception.class,
                () -> service.start(REPLAY, announced::add).toCompletableFuture().join());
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
        JsonObject vectors;
        try (InputStream input = getClass().getResourceAsStream("/inspector-vectors.json")) {
            vectors = JsonParser.parseString(new String(input.readAllBytes(), StandardCharsets.UTF_8))
                    .getAsJsonObject();
        }
        Base64.Decoder base64 = Base64.getDecoder();
        for (SecureChannel.Role reader : SecureChannel.Role.values()) {
            SecureChannel channel = SecureChannel.create(
                    base64.decode(vectors.get("key").getAsString()),
                    vectors.get("session").getAsString(),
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

    private static String packet(int request) {
        return "{\"type\":\"packet\",\"request\":" + request + ",\"ref\":{\"track\":0,\"segment\":0,\"frame\":0}}";
    }

    private static RemoteInspectionEnd ended(RemoteInspectionSession session) throws Exception {
        return session.ended().toCompletableFuture().get(5, TimeUnit.SECONDS);
    }

    private DefaultRemoteInspectionService service(LifetimePolicy lifetime) {
        return new DefaultRemoteInspectionService(inspections(),
                Optional.of(new DefaultRemoteInspectionService.Access(relay, VIEWER, lifetime)), Runnable::run);
    }

    private RemoteInspectionSession start(LifetimePolicy lifetime) {
        service = service(lifetime);
        return service.start(REPLAY, announced::add).toCompletableFuture().join();
    }

    private PacketInspectionService inspections() {
        return new PacketInspectionService() {
            @Override
            public boolean enabled() {
                return true;
            }

            @Override
            public CompletionStage<PacketInspection> open(ReplayId replayId) {
                return CompletableFuture.completedFuture(inspection);
            }
        };
    }

    /** The viewer's side of one connection. */
    private final class Browser {

        private final int number;
        private final SecureChannel channel;

        private Browser(int number, RemoteInspectionSession session) throws IOException {
            this(number, session.link().toString(), SESSION);
        }

        private Browser(int number, String link, String session) throws IOException {
            this.number = number;
            byte[] key = Base64.getUrlDecoder().decode(link.substring(link.indexOf("?k=") + 3));
            byte[] salt = new byte[SecureChannel.SALT_BYTES];
            salt[0] = (byte) number;
            relay.events.joined(number);
            relay.events.received(number, SecureChannel.saltFrame(SecureChannel.HELLO, salt));
            byte[] serverSalt = SecureChannel.readSalt(relay.connection.next(number), SecureChannel.WELCOME);
            channel = SecureChannel.create(
                    key, session, salt, serverSalt, SecureChannel.Role.BROWSER, 1024 * 1024);
        }

        private byte[] seal(String message) {
            assertFits(message);
            return channel.seal(message, 64 * 1024).orElseThrow();
        }

        private void send(String message) {
            relay.events.received(number, seal(message));
        }

        private JsonObject read() throws Exception {
            String message = channel.open(relay.connection.next(number));
            assertFits(message);
            return JsonParser.parseString(message).getAsJsonObject();
        }

        private JsonObject ask(String message) throws Exception {
            send(message);
            return read();
        }
    }

    private static void assertFits(String message) {
        try (InputStream schema = RemoteInspectionTest.class.getResourceAsStream("/schema/inspector.schema.json")) {
            JsonObject root = JsonParser.parseString(new String(schema.readAllBytes(), StandardCharsets.UTF_8))
                    .getAsJsonObject();
            // The validator wants an absolute $id; the file name is what the viewer's generator uses.
            root.remove("$id");
            JsonSchema validator = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V7).getSchema(root.toString());
            assertEquals(Set.of(), validator.validate(message, InputFormat.JSON), message);
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private static final class FakeRelay implements RelayConnector {

        private final FakeConnection connection = new FakeConnection();
        private Events events;
        private boolean refuse;

        @Override
        public CompletionStage<Connection> connect(Events listener) {
            events = listener;
            return refuse
                    ? CompletableFuture.failedFuture(new IOException("refused"))
                    : CompletableFuture.completedFuture(connection);
        }

        @Override
        public void close() {
        }
    }

    private static final class FakeConnection implements RelayConnector.Connection {

        private final Map<Integer, LinkedBlockingQueue<byte[]>> sent = new HashMap<>();
        private final List<Integer> disconnected = new ArrayList<>();
        private boolean closed;

        private synchronized LinkedBlockingQueue<byte[]> queue(int browser) {
            return sent.computeIfAbsent(browser, ignored -> new LinkedBlockingQueue<>());
        }

        private byte[] next(int browser) throws IOException {
            try {
                byte[] frame = queue(browser).poll(5, TimeUnit.SECONDS);
                if (frame == null) {
                    throw new IOException("nothing was sent");
                }
                return frame;
            } catch (InterruptedException exception) {
                throw new IOException(exception);
            }
        }

        @Override
        public String session() {
            return SESSION;
        }

        @Override
        public void send(int browser, byte[] frame) {
            queue(browser).add(frame);
        }

        @Override
        public void disconnect(int browser) {
            disconnected.add(browser);
        }

        @Override
        public CompletionStage<Void> close() {
            closed = true;
            return CompletableFuture.completedFuture(null);
        }
    }

    private static final class FakeInspection implements PacketInspection {

        private PacketQuery query;
        private RuntimeException failure;
        private boolean closed;

        private static PacketSummary summary() {
            return new PacketSummary(new PacketRef(0, 0, 0), 1, 2, 3, 5, "minecraft:test", Optional.empty(), 2);
        }

        @Override
        public InspectionOverview overview() {
            return new InspectionOverview(REPLAY, 10,
                    List.of(new InspectionOverview.InspectedTrack(0, "GLOBAL", Optional.empty(), "", 1)),
                    List.of(new InspectionOverview.PacketType(5, "minecraft:test")), Optional.empty());
        }

        @Override
        public CompletionStage<PacketPage> packets(PacketQuery asked) {
            query = asked;
            return CompletableFuture.completedFuture(new PacketPage(List.of(summary()), Optional.empty()));
        }

        @Override
        public CompletionStage<PacketDetail> packet(PacketRef ref) {
            if (failure != null) {
                return CompletableFuture.failedFuture(failure);
            }
            PacketField field = new PacketField("id", "int", Optional.of("4"), List.of(), false);
            return CompletableFuture.completedFuture(new PacketDetail(summary(), Optional.of("minecraft:overworld"),
                    new byte[] {1, 2},
                    Optional.of(new PacketField("packet", "Test", Optional.empty(), List.of(field), false)),
                    Optional.empty()));
        }

        @Override
        public void close() {
            closed = true;
        }
    }
}
