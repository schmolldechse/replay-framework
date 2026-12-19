package dev.voldechse.replayframework.core.capture;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.TestContexts;
import dev.voldechse.replayframework.adapter.CaptureBridge;
import dev.voldechse.replayframework.adapter.PacketDescriptor;
import dev.voldechse.replayframework.adapter.PacketDisposition;
import dev.voldechse.replayframework.adapter.PacketRegistry;
import dev.voldechse.replayframework.api.id.RecordingSessionId;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.PacketPhase;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

final class CaptureRouterTest {

    private final List<Throwable> adapterFailures = new ArrayList<>();
    private final Map<RecordingSessionId, Throwable> sinkFailures = new HashMap<>();
    private CaptureRouter router;

    @BeforeEach
    void setUp() {
        PacketDescriptor stateful = new PacketDescriptor(
                "play.clientbound.test_state",
                PacketPhase.PLAY,
                PacketDescriptor.Direction.CLIENTBOUND,
                1,
                PacketDisposition.STATEFUL,
                true,
                true,
                true,
                "paper-26.2/test_state");
        PacketDescriptor control = new PacketDescriptor(
                "play.clientbound.test_control",
                PacketPhase.PLAY,
                PacketDescriptor.Direction.CLIENTBOUND,
                2,
                PacketDisposition.CONTROL,
                false,
                false,
                false,
                "paper-26.2/test_control");
        PacketDescriptor sampledOnly = new PacketDescriptor(
                "play.clientbound.test_inventory",
                PacketPhase.PLAY,
                PacketDescriptor.Direction.CLIENTBOUND,
                3,
                PacketDisposition.STATEFUL,
                false,
                true,
                false,
                "paper-26.2/test_inventory");
        router = new CaptureRouter(
                PacketRegistry.of(List.of(stateful, control, sampledOnly)),
                adapterFailures::add,
                sinkFailures::put);
    }

    @Test
    void fansOutOneImmutablePacketOnlyToAcceptingSinks() {
        List<CaptureBridge.CapturePacket> accepted = new ArrayList<>();
        List<CaptureBridge.CapturePacket> rejected = new ArrayList<>();
        router.register(sink(RecordingSessionId.random(), true, accepted, null));
        router.register(sink(RecordingSessionId.random(), false, rejected, null));

        byte[] source = {1, 2, 3};
        router.accept(packet(1, source));
        source[0] = 9;

        assertEquals(1, accepted.size());
        assertTrue(rejected.isEmpty());
        assertArrayEquals(new byte[] {1, 2, 3}, accepted.get(0).payload().toByteArray());
        assertTrue(adapterFailures.isEmpty());
    }

    @Test
    void aPresenceEventCarriesNoPacketAndNeedsNoRegisteredOne() {
        List<CaptureBridge.CapturePacket> accepted = new ArrayList<>();
        router.register(sink(RecordingSessionId.random(), true, accepted, null));
        dev.voldechse.replayframework.adapter.CaptureSubject alex = new dev.voldechse.replayframework.adapter.CaptureSubject(
                dev.voldechse.replayframework.format.track.TrackSubject.player(java.util.UUID.randomUUID()), "Alex");

        // Packet ID 424242 is in no registry.
        router.accept(new CaptureBridge.CapturePacket(
                1L, 1L, 0, dev.voldechse.replayframework.format.PacketPhase.PLAY, 424242,
                dev.voldechse.replayframework.format.PacketPayload.copyOf(new byte[0]),
                dev.voldechse.replayframework.adapter.CaptureContext.presence(alex, true, java.util.UUID.randomUUID())));

        assertEquals(1, accepted.size());
        assertTrue(adapterFailures.isEmpty());
    }

    @Test
    void failingSinkIsRemovedAndDoesNotBlockOtherSinks() {
        RecordingSessionId failingId = RecordingSessionId.random();
        List<CaptureBridge.CapturePacket> healthyPackets = new ArrayList<>();
        router.register(sink(failingId, true, new ArrayList<>(),
                new IllegalStateException("queue failed")));
        router.register(sink(RecordingSessionId.random(), true, healthyPackets, null));

        router.accept(packet(1, new byte[] {4}));
        router.accept(packet(1, new byte[] {5}));

        assertEquals(2, healthyPackets.size());
        assertEquals("queue failed", sinkFailures.get(failingId).getMessage());
    }

    @Test
    void duplicateSessionRegistrationIsRejected() {
        RecordingSessionId id = RecordingSessionId.random();
        router.register(sink(id, true, new ArrayList<>(), null));

        assertThrows(IllegalArgumentException.class,
                () -> router.register(sink(id, true, new ArrayList<>(), null)));
    }

    @Test
    void controlAndUnknownPacketsNeverEnterRecordingSinks() {
        List<CaptureBridge.CapturePacket> received = new ArrayList<>();
        router.register(sink(RecordingSessionId.random(), true, received, null));

        router.accept(packet(2, new byte[] {6}));
        router.accept(packet(99, new byte[] {7}));

        assertTrue(received.isEmpty());
        assertEquals(1, adapterFailures.size());
    }

    /** An adapter records state it read itself as packets no traffic source takes. */
    @Test
    void aPacketTypeNotTakenFromTrafficReachesTheSinks() {
        List<CaptureBridge.CapturePacket> received = new ArrayList<>();
        router.register(sink(RecordingSessionId.random(), true, received, null));

        router.accept(packet(3, new byte[] {9}));

        assertEquals(1, received.size());
        assertTrue(adapterFailures.isEmpty());
    }

    @Test
    void closedRouterRejectsNewRegistrationAndDoesNotEnqueue() {
        List<CaptureBridge.CapturePacket> received = new ArrayList<>();
        router.close();

        assertThrows(IllegalStateException.class,
                () -> router.register(sink(RecordingSessionId.random(), true, received, null)));
        router.accept(packet(1, new byte[] {8}));
        assertTrue(received.isEmpty());
    }

    private static CaptureSink sink(
            RecordingSessionId id,
            boolean accepts,
            List<CaptureBridge.CapturePacket> received,
            RuntimeException failure) {
        return new CaptureSink() {
            @Override
            public RecordingSessionId sessionId() {
                return id;
            }

            @Override
            public boolean accepts(CaptureBridge.CapturePacket packet) {
                return accepts;
            }

            @Override
            public void enqueue(CaptureBridge.CapturePacket packet) {
                if (failure != null) {
                    throw failure;
                }
                received.add(packet);
            }
        };
    }

    private static CaptureBridge.CapturePacket packet(int packetId, byte[] payload) {
        return new CaptureBridge.CapturePacket(
                100L,
                20L,
                0,
                PacketPhase.PLAY,
                packetId,
                PacketPayload.copyOf(payload),
                TestContexts.plain());
    }
}
