package dev.voldechse.replayframework.core.inspect.remote;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import dev.voldechse.replayframework.api.diagnostics.inspect.InspectionOverview;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketDetail;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketField;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketInspection;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketInspectionService;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketPage;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketQuery;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketRef;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketSummary;
import dev.voldechse.replayframework.api.diagnostics.inspect.remote.RemoteInspectionSession;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.remote.RemoteSessionEnd;
import dev.voldechse.replayframework.core.remote.FakeRelay;
import dev.voldechse.replayframework.core.remote.LifetimePolicy;
import dev.voldechse.replayframework.core.remote.RelaySessions;
import dev.voldechse.replayframework.core.remote.TestBrowser;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class RemoteInspectionTest {

    private static final ReplayId REPLAY = new ReplayId(new UUID(0, 7));
    private static final URI VIEWER = URI.create("https://viewer.example/replays");
    private static final LifetimePolicy PATIENT = LifetimePolicy.withIdleTimeout(Duration.ofMinutes(30));

    private final FakeRelay relay = new FakeRelay();
    private final FakeInspection inspection = new FakeInspection();
    private final List<Integer> announced = new ArrayList<>();
    private final RelaySessions sessions =
            new RelaySessions(Optional.of(new RelaySessions.Access(relay, VIEWER)), Runnable::run);

    @AfterEach
    void close() {
        sessions.close();
    }

    @Test
    void aBrowserWithTheKeyOfTheLinkReadsThePackets() throws Exception {
        RemoteInspectionSession session = start();
        assertTrue(session.link().toString()
                .startsWith("https://viewer.example/replays/inspect/" + FakeRelay.SESSION + "#k="));
        TestBrowser browser = browser(session);

        JsonObject overview = browser.ask("{\"type\":\"overview\",\"request\":1}");
        assertEquals(REPLAY.value().toString(), overview.getAsJsonObject("overview").get("replayId").getAsString());
        assertEquals(List.of(1), announced);

        JsonObject page = browser.ask("{\"type\":\"packets\",\"request\":2,\"query\":{\"track\":0,\"packetIds\":[5],"
                + "\"resumeAt\":{\"track\":0,\"segment\":1,\"frame\":2}}}");
        assertEquals(1, page.getAsJsonObject("page").getAsJsonArray("packets").size());
        assertEquals(new PacketQuery(0, 0, Long.MAX_VALUE, Set.of(5), Optional.of(new PacketRef(0, 1, 2)), 100),
                inspection.query);
        assertEquals(0, session.packetsOpened(), "a list opens no packet");

        JsonObject detail = browser.ask(packet(3));
        assertEquals("AQI=", detail.getAsJsonObject("packet").get("payload").getAsString());

        session.close();
        assertEquals("STOPPED", browser.read().get("reason").getAsString());
        assertEquals(new RemoteSessionEnd(RemoteSessionEnd.Reason.STOPPED, 1),
                session.ended().toCompletableFuture().get(5, TimeUnit.SECONDS));
        assertEquals(1, session.packetsOpened());
        assertTrue(inspection.closed);
    }

    @Test
    void onlyWhatTheInspectionSaysAboutAQueryReachesTheBrowser() throws Exception {
        TestBrowser browser = browser(start());

        inspection.failure = new IllegalArgumentException("there is no such packet");
        assertEquals("there is no such packet", browser.ask(packet(1)).get("message").getAsString());

        inspection.failure = new UncheckedIOException(new IOException("C:/server/secret"));
        assertEquals("the packets cannot be read; see the server log",
                browser.ask(packet(2)).get("message").getAsString());
    }

    @Test
    void anUnreachableRelayClosesTheInspection() {
        relay.refuse = true;

        assertThrows(Exception.class, this::start);

        assertTrue(inspection.closed);
    }

    @Test
    void withoutARelayNothingIsOpened() {
        try (RelaySessions none = new RelaySessions(Optional.empty(), Runnable::run)) {
            DefaultRemoteInspectionService service =
                    new DefaultRemoteInspectionService(inspections(), none, PATIENT);

            assertFalse(service.available());
            assertThrows(Exception.class,
                    () -> service.start(REPLAY, announced::add).toCompletableFuture().join());
        }
    }

    private static String packet(int request) {
        return "{\"type\":\"packet\",\"request\":" + request + ",\"ref\":{\"track\":0,\"segment\":0,\"frame\":0}}";
    }

    private RemoteInspectionSession start() {
        return new DefaultRemoteInspectionService(inspections(), sessions, PATIENT)
                .start(REPLAY, announced::add)
                .toCompletableFuture()
                .join();
    }

    private TestBrowser browser(RemoteInspectionSession session) throws IOException {
        return new TestBrowser(relay, 1, "inspect", session.link(), "/schema/inspector.schema.json");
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
