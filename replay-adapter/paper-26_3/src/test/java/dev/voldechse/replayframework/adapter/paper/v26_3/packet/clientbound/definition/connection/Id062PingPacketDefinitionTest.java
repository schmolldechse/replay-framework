package dev.voldechse.replayframework.adapter.paper.v26_3.packet.clientbound.definition.connection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.IncompatibleAdapterException;
import dev.voldechse.replayframework.adapter.PacketDescriptor;
import dev.voldechse.replayframework.adapter.PacketDisposition;
import dev.voldechse.replayframework.adapter.codec.PacketCodec;
import dev.voldechse.replayframework.adapter.paper.v26_3.Paper26_3PacketRegistry;
import dev.voldechse.replayframework.adapter.paper.v26_3.packet.clientbound.Paper26_3ClientboundPacketCatalog;
import dev.voldechse.replayframework.adapter.paper.v26_3.playback.Paper26_3ReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.playback.PlaybackIdentityContext;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.PacketPhase;
import dev.voldechse.replayframework.format.RawPacketFrame;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.ProtocolInfo;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.VarInt;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundPingPacket;
import net.minecraft.network.protocol.common.ServerboundPongPacket;
import net.minecraft.network.protocol.game.GameProtocols;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

final class Id062PingPacketDefinitionTest {

    private static final int PACKET_ID = 62;
    private static final int PONG_PACKET_ID = 45;
    private static final String TYPE_NAME = "play.clientbound.minecraft:ping";
    private static final UUID OBSERVER_ID =
            UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID SESSION_ID =
            UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final int[] CHALLENGE_IDS = {
        Integer.MIN_VALUE,
        Integer.MIN_VALUE + 1,
        -1,
        0,
        1,
        0x01234567,
        Integer.MAX_VALUE - 1,
        Integer.MAX_VALUE
    };

    @BeforeAll
    static void bootstrapMinecraftRegistries() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    @Test
    void classifiesPingAsDiscardedAndNonReplayableConnectionControl() {
        var definition = new Id062PingPacketDefinition();

        assertEquals(PACKET_ID, definition.packetId());
        assertEquals(0x3E, Id062PingPacketDefinition.PACKET_ID);
        assertEquals("minecraft:ping", Id062PingPacketDefinition.IDENTIFIER);
        assertEquals(TYPE_NAME, definition.typeName());
        assertEquals(PacketDisposition.CONTROL, definition.classification().disposition());
        assertFalse(definition.captureDisposition().captures());
        assertFalse(definition.classification().replayable());
        assertFalse(definition.classification().checkpointRelevant());
        assertEquals(
                PacketDescriptor.PlaybackScope.UNSAFE,
                definition.classification().playbackScope());
    }

    @Test
    void registersExactlyOnceInConnectionDomainCatalogAndPaperRegistry() {
        var domainMatches = ConnectionPacketDefinitions.definitions().stream()
                .filter(definition -> TYPE_NAME.equals(definition.typeName()))
                .toList();
        var catalogMatches = Paper26_3ClientboundPacketCatalog.catalog().definitions().stream()
                .filter(definition -> TYPE_NAME.equals(definition.typeName()))
                .toList();

        assertEquals(1, domainMatches.size());
        assertInstanceOf(Id062PingPacketDefinition.class, domainMatches.getFirst());
        assertEquals(1, catalogMatches.size());
        assertInstanceOf(Id062PingPacketDefinition.class, catalogMatches.getFirst());

        var descriptor = Paper26_3PacketRegistry.discover()
                .find(PacketPhase.PLAY, PacketDescriptor.Direction.CLIENTBOUND, PACKET_ID)
                .orElseThrow();
        assertEquals(TYPE_NAME, descriptor.typeName());
        assertEquals(PacketDisposition.CONTROL, descriptor.disposition());
        assertFalse(descriptor.capturedFromTraffic());
        assertFalse(descriptor.replayable());
        assertFalse(descriptor.checkpointRelevant());
        assertEquals(PacketDescriptor.PlaybackScope.UNSAFE, descriptor.playbackScope());
        assertTrue(Paper26_3ClientboundPacketCatalog.explicitlyClassifies(TYPE_NAME));
    }

    @Test
    void blocksValidChallengeAndMalformedPayloadsBeforePlaybackDecodeOrEncode() {
        var definition = new Id062PingPacketDefinition();
        AtomicInteger decodes = new AtomicInteger();
        AtomicInteger encodes = new AtomicInteger();
        PacketCodec<Object> codec = failingCodec(decodes, encodes);

        for (byte[] payload : new byte[][] {
            new byte[0],
            new byte[] {0},
            new byte[] {0, 0, 0, 0},
            new byte[] {1, 2, 3, 4},
            new byte[] {(byte) 0xFF, (byte) 0x80, 0}
        }) {
            IncompatibleAdapterException failure = assertThrows(
                    IncompatibleAdapterException.class,
                    () -> definition.handlePlayback(frame(payload), descriptor(), codec, rewriter()));
            assertEquals(
                    "packet descriptor is not permitted for playback: " + TYPE_NAME,
                    failure.getMessage());
        }

        assertEquals(0, decodes.get());
        assertEquals(0, encodes.get());
    }

    @Test
    void blocksAlreadyDecodedChallengesWithoutInspectingTheirType() {
        IncompatibleAdapterException failure = assertThrows(
                IncompatibleAdapterException.class,
                () -> new Id062PingPacketDefinition().rewrite(
                        new Object(), descriptor(), rewriter()));

        assertEquals(
                "packet descriptor is not permitted for playback: " + TYPE_NAME,
                failure.getMessage());
    }

    @Test
    void nativeProtocolsUseExpectedIdsAndEchoEverySignedChallengeInPong() {
        ProtocolInfo<?> clientbound = clientboundProtocol();
        ProtocolInfo<?> serverbound = serverboundProtocol();

        for (int challengeId : CHALLENGE_IDS) {
            ByteBuf encodedPing = encodePacket(clientbound, new ClientboundPingPacket(challengeId));
            try {
                ByteBuf wire = encodedPing.duplicate();
                assertEquals(PACKET_ID, VarInt.read(wire));
                assertEquals(Integer.BYTES, wire.readableBytes());
                assertEquals(challengeId, wire.readInt());
                assertFalse(wire.isReadable());

                ClientboundPingPacket decodedPing = assertInstanceOf(
                        ClientboundPingPacket.class, decode(clientbound, encodedPing));
                assertEquals(challengeId, decodedPing.getId());
                assertFalse(encodedPing.isReadable());

                ByteBuf encodedPong = encodePacket(
                        serverbound, new ServerboundPongPacket(decodedPing.getId()));
                try {
                    ByteBuf pongWire = encodedPong.duplicate();
                    assertEquals(PONG_PACKET_ID, VarInt.read(pongWire));
                    assertEquals(challengeId, pongWire.readInt());
                    assertFalse(pongWire.isReadable());

                    ServerboundPongPacket decodedPong = assertInstanceOf(
                            ServerboundPongPacket.class, decode(serverbound, encodedPong));
                    assertEquals(decodedPing.getId(), decodedPong.getId());
                    assertFalse(encodedPong.isReadable());
                } finally {
                    encodedPong.release();
                }
            } finally {
                encodedPing.release();
            }
        }
    }

    @Test
    void nativeClientboundProtocolRejectsEveryTruncatedFixedWidthChallenge() {
        ProtocolInfo<?> protocol = clientboundProtocol();

        for (int payloadLength = 0; payloadLength < Integer.BYTES; payloadLength++) {
            ByteBuf truncated = Unpooled.buffer();
            try {
                VarInt.write(truncated, PACKET_ID);
                truncated.writeZero(payloadLength);
                assertThrows(RuntimeException.class, () -> decode(protocol, truncated));
            } finally {
                truncated.release();
            }
        }
    }

    @Test
    void nativeClientboundProtocolLeavesFollowingPacketBytesUnread() {
        ProtocolInfo<?> protocol = clientboundProtocol();
        ByteBuf encoded = encodePacket(protocol, new ClientboundPingPacket(0x12345678));
        try {
            encoded.writeByte(0x7A);
            ClientboundPingPacket decoded = assertInstanceOf(
                    ClientboundPingPacket.class, decode(protocol, encoded));
            assertEquals(0x12345678, decoded.getId());
            assertEquals(0x7A, encoded.readUnsignedByte());
            assertFalse(encoded.isReadable());
        } finally {
            encoded.release();
        }
    }

    private static ProtocolInfo<?> clientboundProtocol() {
        return GameProtocols.CLIENTBOUND_TEMPLATE.bind(
                RegistryFriendlyByteBuf.decorator(RegistryAccess.EMPTY));
    }

    private static ProtocolInfo<?> serverboundProtocol() {
        return GameProtocols.SERVERBOUND_TEMPLATE.bind(
                RegistryFriendlyByteBuf.decorator(RegistryAccess.EMPTY),
                new GameProtocols.Context() {
                    @Override
                    public boolean hasInfiniteMaterials() {
                        return false;
                    }

                    @Override
                    public boolean canUseCommandBlocks() {
                        return false;
                    }
                });
    }

    private static Paper26_3ReplayPacketRewriter rewriter() {
        return new Paper26_3ReplayPacketRewriter(
                new PlaybackIdentityContext(OBSERVER_ID, SESSION_ID),
                Set.of(OBSERVER_ID),
                Set.of(999));
    }

    private static PacketDescriptor descriptor() {
        return new PacketDescriptor(
                TYPE_NAME,
                PacketPhase.PLAY,
                PacketDescriptor.Direction.CLIENTBOUND,
                PACKET_ID,
                PacketDisposition.CONTROL,
                false,
                false,
                false,
                "paper-26.3/" + TYPE_NAME,
                PacketDescriptor.PlaybackScope.UNSAFE);
    }

    private static RawPacketFrame frame(byte[] payload) {
        return new RawPacketFrame(0L, 0L, 0, PacketPhase.PLAY, PACKET_ID, PacketPayload.copyOf(payload));
    }

    private static PacketCodec<Object> failingCodec(
            AtomicInteger decodes, AtomicInteger encodes) {
        return new PacketCodec<>() {
            @Override
            public EncodedPacket encode(Object packet) {
                encodes.incrementAndGet();
                throw new AssertionError("blocked ping must not encode");
            }

            @Override
            public Object decode(RawPacketFrame ignored) {
                decodes.incrementAndGet();
                throw new AssertionError("blocked ping must not decode");
            }
        };
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static ByteBuf encodePacket(ProtocolInfo<?> protocol, Packet<?> packet) {
        ByteBuf buffer = Unpooled.buffer();
        try {
            ((StreamCodec) protocol.codec()).encode(buffer, packet);
            return buffer;
        } catch (RuntimeException | Error failure) {
            buffer.release();
            throw failure;
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static Packet<?> decode(ProtocolInfo<?> protocol, ByteBuf buffer) {
        return (Packet<?>) ((StreamCodec) protocol.codec()).decode(buffer);
    }
}
