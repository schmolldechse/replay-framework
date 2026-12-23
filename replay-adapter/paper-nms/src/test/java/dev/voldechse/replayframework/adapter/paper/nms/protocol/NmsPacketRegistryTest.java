package dev.voldechse.replayframework.adapter.paper.nms.protocol;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.IncompatibleAdapterException;
import dev.voldechse.replayframework.adapter.capture.CaptureBridge;
import dev.voldechse.replayframework.adapter.checkpoint.CheckpointEncoder;
import dev.voldechse.replayframework.adapter.content.StubRecordedContent;
import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.packet.PacketDisposition;
import dev.voldechse.replayframework.adapter.paper.nms.NmsReplayAdapter;
import dev.voldechse.replayframework.adapter.paper.nms.release.NmsAdapterVersion;
import dev.voldechse.replayframework.adapter.paper.nms.release.NmsVersionAdapterProvider;
import dev.voldechse.replayframework.adapter.paper.nms.version.AdapterVersion;
import dev.voldechse.replayframework.adapter.paper.protocol.PaperPacketRegistry;
import dev.voldechse.replayframework.adapter.paper.protocol.ProtocolPacket;
import dev.voldechse.replayframework.adapter.paper.protocol.ProtocolSnapshot;
import dev.voldechse.replayframework.adapter.playback.PlaybackBridge;
import dev.voldechse.replayframework.adapter.playback.PlaybackIdentityContext;
import dev.voldechse.replayframework.adapter.playback.StubPlaybackBridge;
import dev.voldechse.replayframework.adapter.provider.TestedRelease;
import dev.voldechse.replayframework.format.PacketPhase;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

final class NmsPacketRegistryTest {

    private static final AdapterVersion VERSION = new NmsAdapterVersion();

    @BeforeAll
    static void initializePaperRegistries() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void everyPaperClientboundPacketHasExactlyOneDescriptor() {
        ProtocolSnapshot snapshot =
                introspector().inspect();
        PaperPacketRegistry registry = NmsPacketRegistry.fromSnapshot(VERSION, snapshot);

        Set<PacketKey> expectedKeys = snapshot.clientboundPackets().stream()
                .map(PacketKey::from)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        Set<PacketKey> actualKeys = registry.descriptors().stream()
                .map(PacketKey::from)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());

        assertEquals(expectedKeys, actualKeys);
        assertEquals(snapshot.clientboundPackets().size(), registry.descriptors().size());

        Map<PacketKey, ProtocolPacket> expectedByKey =
                snapshot.clientboundPackets().stream()
                        .collect(java.util.stream.Collectors.toUnmodifiableMap(
                                PacketKey::from,
                                packetType -> packetType));
        for (PacketDescriptor descriptor : registry.descriptors()) {
            ProtocolPacket packetType = expectedByKey.get(PacketKey.from(descriptor));
            assertNotNull(packetType);
            assertEquals(packetType.typeName(), descriptor.typeName());
            assertEquals(packetType.codecKey(), descriptor.codecKey());
        }
    }

    @Test
    void aServerWithAnotherPacketIsRefusedByName() {
        ProtocolSnapshot live = introspector().inspect();
        List<ProtocolPacket> packets = new ArrayList<>(live.clientboundPackets());
        packets.add(new ProtocolPacket(
                PacketPhase.PLAY,
                PacketDescriptor.Direction.CLIENTBOUND,
                "play.clientbound.minecraft:new_packet",
                Integer.MAX_VALUE,
                NmsPacketRegistry.codecPrefix(VERSION.adapterId()) + "play.clientbound.minecraft:new_packet"));

        IncompatibleAdapterException refused = assertThrows(IncompatibleAdapterException.class,
                () -> NmsPacketRegistry.fromSnapshot(VERSION, hotfix(live.protocolVersion(), packets)));

        assertTrue(refused.getMessage().contains("unknown to the adapter: [play.clientbound.minecraft:new_packet]"),
                refused.getMessage());
    }

    @Test
    void aServerThatLacksAPacketIsRefusedByName() {
        ProtocolSnapshot live = introspector().inspect();
        List<ProtocolPacket> packets = live.clientboundPackets().stream()
                .filter(packet -> !packet.typeName().equals("play.clientbound.minecraft:remove_entities"))
                .toList();

        IncompatibleAdapterException refused = assertThrows(IncompatibleAdapterException.class,
                () -> NmsPacketRegistry.fromSnapshot(VERSION, hotfix(live.protocolVersion(), packets)));

        assertTrue(refused.getMessage().contains("missing on the server: [play.clientbound.minecraft:remove_entities]"),
                refused.getMessage());
    }

    @Test
    void aHotfixWithTheSamePacketsFitsWhateverItsProtocol() {
        ProtocolSnapshot live = introspector().inspect();

        for (int protocol : new int[] {live.protocolVersion(), live.protocolVersion() + 1}) {
            PaperPacketRegistry registry =
                    NmsPacketRegistry.fromSnapshot(VERSION, hotfix(protocol, live.clientboundPackets()));

            assertEquals(NmsPacketRegistry.fromSnapshot(VERSION, live).fingerprint(), registry.fingerprint());
        }
    }

    @Test
    void thePacketIdsAreTheServers() {
        ProtocolSnapshot live = introspector().inspect();
        List<ProtocolPacket> moved = live.clientboundPackets().stream()
                .map(packet -> new ProtocolPacket(packet.phase(), packet.direction(), packet.typeName(),
                        packet.packetId() + 1, packet.codecKey()))
                .toList();

        PaperPacketRegistry registry = NmsPacketRegistry.fromSnapshot(VERSION, hotfix(live.protocolVersion() + 1, moved));

        String name = "play.clientbound.minecraft:add_entity";
        assertEquals(NmsPacketRegistry.fromSnapshot(VERSION, live).find(name).orElseThrow().packetId() + 1,
                registry.find(name).orElseThrow().packetId());
        assertNotEquals(NmsPacketRegistry.fromSnapshot(VERSION, live).fingerprint(), registry.fingerprint());
    }

    @Test
    void controlAndUnsupportedPacketsAreNeverCapturedOrReplayed() {
        ProtocolSnapshot snapshot =
                introspector().inspect();
        PaperPacketRegistry registry = NmsPacketRegistry.fromSnapshot(VERSION, snapshot);

        List<PacketDescriptor> blocked = registry.descriptors().stream()
                .filter(descriptor -> descriptor.disposition() == PacketDisposition.CONTROL
                        || descriptor.disposition() == PacketDisposition.UNSUPPORTED)
                .toList();

        assertFalse(blocked.isEmpty());
        for (PacketDescriptor descriptor : blocked) {
            assertFalse(descriptor.capturedFromTraffic());
            assertFalse(descriptor.replayable());
            assertFalse(descriptor.checkpointRelevant());
            assertFalse(registry.capturedFromTraffic(
                    descriptor.phase(), descriptor.direction(), descriptor.packetId()));
            assertFalse(registry.replayAllowed(
                    descriptor.phase(), descriptor.direction(), descriptor.packetId()));
        }
    }

    @Test
    void registryFingerprintIsStableForEquivalentInputOrder() {
        ProtocolSnapshot snapshot =
                introspector().inspect();
        PaperPacketRegistry first = NmsPacketRegistry.fromSnapshot(VERSION, snapshot);

        List<ProtocolPacket> reversed =
                new ArrayList<>(snapshot.clientboundPackets());
        java.util.Collections.reverse(reversed);
        PaperPacketRegistry second = NmsPacketRegistry.fromSnapshot(VERSION,
                new ProtocolSnapshot(
                        snapshot.minecraftVersion(), snapshot.protocolVersion(), reversed));

        assertEquals(first.fingerprint(), second.fingerprint());
    }

    @Test
    void paperAdapterCarriesExactDescriptorAndFingerprint() {
        ProtocolSnapshot snapshot =
                introspector().inspect();
        PaperPacketRegistry registry = NmsPacketRegistry.fromSnapshot(VERSION, snapshot);
        CaptureBridge captureBridge = noOpCaptureBridge();
        CheckpointEncoder checkpointEncoder = request -> CompletableFuture.failedFuture(
                new AssertionError("test checkpoint encoder must not be invoked"));
        PlaybackBridge playbackBridge = noOpPlaybackBridge();

        NmsReplayAdapter adapter = new NmsReplayAdapter(
                VERSION,
                captureBridge,
                checkpointEncoder,
                new StubRecordedContent(),
                ignored -> playbackBridge,
                frame -> {
                    throw new AssertionError("test packet inspector must not be invoked");
                });

        assertEquals(VERSION.adapterId(), adapter.descriptor().adapterId());
        assertEquals(snapshot.protocolVersion(), adapter.descriptor().protocolVersion());
        assertEquals(1, adapter.descriptor().payloadVersion());
        assertEquals(registry.fingerprint(), adapter.descriptor().registryFingerprint());
        assertEquals(registry.fingerprint(), adapter.packetRegistry().fingerprint());
        adapter.verifyDescriptorAndRegistry();
    }

    @Test
    void theAdapterIsTestedWithTheReleaseItIsBuiltFor() {
        ProtocolSnapshot live = introspector().inspect();

        assertTrue(new NmsVersionAdapterProvider().testedReleases().contains(
                new TestedRelease(live.minecraftVersion(), live.protocolVersion())));
    }

    private static NmsProtocolIntrospector introspector() {
        return new NmsProtocolIntrospector(VERSION.adapterId());
    }

    /** The first hotfix of the version the tests run against. */
    private static ProtocolSnapshot hotfix(int protocol, List<ProtocolPacket> packets) {
        return new ProtocolSnapshot(
                VERSION.testedReleases().getFirst().minecraftVersion() + ".1", protocol, packets);
    }
    private static CaptureBridge noOpCaptureBridge() {
        return new CaptureBridge() {
            @Override
            public void install(PacketSink sink, FailureHandler failureHandler) {
            }

            @Override
            public void uninstall() {
            }

            @Override
            public boolean installed() {
                return false;
            }
        };
    }

    private static PlaybackBridge noOpPlaybackBridge() {
        return new StubPlaybackBridge() {
            @Override
            public void setIdentityContext(PlaybackIdentityContext context) {
                java.util.Objects.requireNonNull(context);
            }

            @Override
            protected void resetView() {
            }

            @Override
            public void close() {
            }
        };
    }

    private record PacketKey(
            PacketPhase phase,
            PacketDescriptor.Direction direction,
            int packetId) {

        private static PacketKey from(ProtocolPacket packetType) {
            return new PacketKey(packetType.phase(), packetType.direction(), packetType.packetId());
        }

        private static PacketKey from(PacketDescriptor descriptor) {
            return new PacketKey(descriptor.phase(), descriptor.direction(), descriptor.packetId());
        }
    }
}
