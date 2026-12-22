package dev.voldechse.replayframework.core.report;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import dev.voldechse.replayframework.api.diagnostics.PublishedReport;
import dev.voldechse.replayframework.api.id.ReplayId;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReportPublishingTest {

    private static final byte[] REPORT = "{\"schema\":1,\"note\":\"Steve in myserver:arena\"}"
            .getBytes(StandardCharsets.UTF_8);
    private static final ReplayId REPLAY = new ReplayId(new UUID(0, 7));

    private final ReportEnvelope envelope = new ReportEnvelope();

    @TempDir
    Path directory;

    @Test
    void sealsWithAFreshKeyAndHidesTheReport() throws Exception {
        ReportEnvelope.Sealed first = envelope.seal(REPORT);
        ReportEnvelope.Sealed second = envelope.seal(REPORT);

        assertArrayEquals(REPORT, envelope.open(first.bytes(), first.key()));
        assertEquals(43, first.key().length());
        assertFalse(first.key().equals(second.key()));
        assertEquals("RFR1", new String(first.bytes(), 0, 4, StandardCharsets.US_ASCII));
        assertFalse(new String(first.bytes(), StandardCharsets.ISO_8859_1).contains("Steve"));
        assertFalse(first.toString().contains(first.key()));
    }

    @Test
    void refusesWrongKeysAndChangedBytes() {
        ReportEnvelope.Sealed sealed = envelope.seal(REPORT);

        assertThrows(IOException.class, () -> envelope.open(sealed.bytes(), envelope.seal(REPORT).key()));
        assertThrows(IOException.class, () -> envelope.open(sealed.bytes(), "not a key"));
        byte[] changed = sealed.bytes().clone();
        changed[changed.length - 1] ^= 1;
        assertThrows(IOException.class, () -> envelope.open(changed, sealed.key()));
        byte[] otherVersion = sealed.bytes().clone();
        otherVersion[4] = 2;
        assertThrows(IOException.class, () -> envelope.open(otherVersion, sealed.key()));
    }

    /** The viewer's tests open the same file, so both sides read one format. */
    @Test
    void opensTheFixtureOfTheViewer() throws Exception {
        Path fixtures = Path.of("..", "replay-viewer", "src", "lib", "fixtures");

        byte[] report = envelope.open(
                Files.readAllBytes(fixtures.resolve("sample.replayreport")),
                Files.readString(fixtures.resolve("sample.replayreport.key")).strip());

        assertTrue(new String(report, StandardCharsets.UTF_8).startsWith("{\"schema\":1"));
    }

    @Test
    void writesAFileWithoutAStore() throws Exception {
        PublishedReport published = publisher(Optional.empty())
                .publish(PublishedReport.Kind.REPLAY, REPLAY, REPORT);

        Path file = published.file().orElseThrow();
        assertEquals(directory.resolve(REPLAY.toString()).toAbsolutePath(), file.getParent());
        assertEquals(file.toString(), published.location());
        assertEquals(Optional.of(URI.create("https://viewer.example")), published.link());
        assertTrue(published.uploadFailure().isEmpty());
        assertArrayEquals(REPORT, envelope.open(Files.readAllBytes(file), published.key()));
        assertFalse(published.toString().contains(published.key()));
    }

    @Test
    void theFilesOfADeletedReplayGoWithIt() throws Exception {
        ReplayId other = new ReplayId(new UUID(0, 8));
        ReportPublisher publisher = publisher(Optional.empty());
        publisher.publish(PublishedReport.Kind.REPLAY, REPLAY, REPORT);
        publisher.publish(PublishedReport.Kind.SESSION, REPLAY, REPORT);
        Path kept = publisher.publish(PublishedReport.Kind.REPLAY, other, REPORT).file().orElseThrow();
        assertEquals(List.of(REPLAY, other), publisher.replays());

        publisher.drop(REPLAY);

        assertEquals(List.of(other), publisher.replays());
        assertFalse(Files.exists(directory.resolve(REPLAY.toString())));
        assertTrue(Files.exists(kept));
    }

    @Test
    void uploadsToBytebinAndLinksTheViewer() throws Exception {
        AtomicReference<byte[]> stored = new AtomicReference<>();
        HttpServer server = bytebin(201, stored);
        try {
            PublishedReport published = publisher(Optional.of(store(server)))
                    .publish(PublishedReport.Kind.SESSION, REPLAY, REPORT);

            assertEquals("aBc123", published.location());
            assertEquals(URI.create("https://viewer.example/report/aBc123#k=" + published.key()),
                    published.link().orElseThrow());
            assertTrue(published.file().isEmpty());
            assertArrayEquals(REPORT, envelope.open(stored.get(), published.key()));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void fallsBackToAFileWhenTheStoreRefuses() throws Exception {
        HttpServer server = bytebin(500, new AtomicReference<>());
        try {
            PublishedReport published = publisher(Optional.of(store(server)))
                    .publish(PublishedReport.Kind.REPLAY, REPLAY, REPORT);

            assertEquals("the report store answered with status 500", published.uploadFailure().orElseThrow());
            assertArrayEquals(REPORT, envelope.open(
                    Files.readAllBytes(published.file().orElseThrow()), published.key()));
        } finally {
            server.stop(0);
        }
    }

    private ReportPublisher publisher(Optional<ReportStore.Linked> store) {
        return new ReportPublisher(directory, store, Optional.of(URI.create("https://viewer.example")),
                Clock.systemUTC());
    }

    private static ReportStore.Linked store(HttpServer server) {
        URI address = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
        return new ReportStore.Linked(URI.create("https://viewer.example/"), new BytebinReportStore(address));
    }

    private static HttpServer bytebin(int status, AtomicReference<byte[]> stored) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/post", exchange -> {
            stored.set(exchange.getRequestBody().readAllBytes());
            exchange.getResponseHeaders().add("Location", "aBc123");
            exchange.sendResponseHeaders(status, -1);
            exchange.close();
        });
        server.start();
        return server;
    }
}
