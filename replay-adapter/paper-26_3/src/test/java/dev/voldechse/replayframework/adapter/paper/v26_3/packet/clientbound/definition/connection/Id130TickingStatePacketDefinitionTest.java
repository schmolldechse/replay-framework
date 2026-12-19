package dev.voldechse.replayframework.adapter.paper.v26_3.packet.clientbound.definition.connection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.PacketDescriptor;
import dev.voldechse.replayframework.adapter.PacketDisposition;
import dev.voldechse.replayframework.adapter.codec.PacketCodec;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketCheckpointFamily;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketRewriteResult;
import dev.voldechse.replayframework.adapter.paper.playback.ViewerSimulation;
import dev.voldechse.replayframework.adapter.paper.v26_3.playback.Paper26_3ReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.playback.PlaybackIdentityContext;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.PacketPhase;
import dev.voldechse.replayframework.format.RawPacketFrame;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.ProtocolInfo;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundTickingStatePacket;
import net.minecraft.network.protocol.game.GameProtocols;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

final class Id130TickingStatePacketDefinitionTest {

    private static final String TYPE_NAME = "play.clientbound.minecraft:ticking_state";
    private static final UUID OBSERVER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID SESSION_ID = UUID.fromString("00000000-0000-0000-0000-000000000002");

    @BeforeAll
    static void bootstrapMinecraftRegistries() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    @Test
    void classifiesTickingAsSafeCheckpointedGlobalState() {
        var definition = new Id130TickingStatePacketDefinition();

        assertEquals(130, definition.packetId());
        assertEquals(0x82, Id130TickingStatePacketDefinition.PACKET_ID);
        assertEquals(TYPE_NAME, definition.typeName());
        assertEquals(PacketDisposition.STATEFUL, definition.classification().disposition());
        assertTrue(definition.classification().replayable());
        assertTrue(definition.classification().checkpointRelevant());
        assertEquals(PacketDescriptor.PlaybackScope.SAFE, definition.classification().playbackScope());
        assertEquals(PacketCheckpointFamily.GLOBAL_STATE, definition.checkpointFamily().orElseThrow());
        assertTrue(definition.captureDisposition().captures());
    }

    @Test
    void playbackSendsWhatTheSimulationDecidesAndNotTheRecordedRate() {
        var definition = new Id130TickingStatePacketDefinition();
        var rewriter = rewriter();
        rewriter.simulation().playback(true, 2.0D);

        ClientboundTickingStatePacket sent = rewrite(definition, rewriter, 5.0F, false);

        assertEquals(40.0F, sent.tickRate());
        assertFalse(sent.isFrozen());
    }

    @Test
    void aRecordedFreezeFreezesTheViewerWhileThePlaybackRuns() {
        var definition = new Id130TickingStatePacketDefinition();
        var rewriter = rewriter();
        rewriter.simulation().playback(true, 1.0D);

        ClientboundTickingStatePacket frozen = rewrite(definition, rewriter, 20.0F, true);
        assertTrue(frozen.isFrozen());
        assertEquals(20.0F, frozen.tickRate());

        assertFalse(rewrite(definition, rewriter, 20.0F, false).isFrozen());
    }

    @Test
    void aPausedPlaybackStaysFrozenWhateverTheRecordingSays() {
        var definition = new Id130TickingStatePacketDefinition();
        var rewriter = rewriter();
        rewriter.simulation().playback(false, 1.0D);

        assertTrue(rewrite(definition, rewriter, 20.0F, false).isFrozen());
        assertEquals(new ViewerSimulation.State(20.0F, true, 0.0D), rewriter.simulation().state());
    }

    @Test
    void nativeProtocolUsesId130AndRoundTripsAllTickingStateFields() {
        ProtocolInfo<?> protocol = protocol();
        int[] tickRateBits = {
            0x00000000, // positive zero
            0x80000000, // negative zero
            0x00000001, // smallest positive subnormal
            0x3F800000, // 1.0
            0x41A00000, // 20.0
            0x7F7FFFFF, // largest finite positive value
            0xFF7FFFFF, // largest finite negative value
            0x7F800000, // positive infinity
            0xFF800000, // negative infinity
            0x7FC00000 // NaN
        };

        for (int rateBits : tickRateBits) {
            for (boolean frozen : new boolean[] {false, true}) {
                assertNativeRoundTrip(protocol, rateBits, frozen);
            }
        }
    }

    @Test
    void nativeProtocolRejectsMissingAndTruncatedFields() {
        ProtocolInfo<?> protocol = protocol();

        for (byte[] payload : new byte[][] {
            new byte[0],
            new byte[] {0},
            new byte[] {0, 0},
            new byte[] {0, 0, 0},
            new byte[] {0, 0, 0, 0}
        }) {
            ByteBuf encoded = Unpooled.buffer();
            try {
                writeVarInt(encoded, Id130TickingStatePacketDefinition.PACKET_ID);
                encoded.writeBytes(payload);
                assertThrows(RuntimeException.class, () -> decode(protocol, encoded));
            } finally {
                encoded.release();
            }
        }
    }

    private static void assertNativeRoundTrip(ProtocolInfo<?> protocol, int expectedRateBits, boolean expectedFrozen) {
        float expectedRate = Float.intBitsToFloat(expectedRateBits);
        ByteBuf encoded = Unpooled.buffer();
        try {
            encode(protocol, encoded, new ClientboundTickingStatePacket(expectedRate, expectedFrozen));

            ByteBuf wireView = encoded.duplicate();
            assertEquals(Id130TickingStatePacketDefinition.PACKET_ID, readVarInt(wireView));
            assertEquals(expectedRateBits, wireView.readInt());
            assertEquals(expectedFrozen, wireView.readBoolean());
            assertFalse(wireView.isReadable());

            ClientboundTickingStatePacket decoded = assertInstanceOf(
                    ClientboundTickingStatePacket.class, decode(protocol, encoded));
            assertEquals(expectedRateBits, Float.floatToRawIntBits(decoded.tickRate()));
            assertEquals(expectedFrozen, decoded.isFrozen());
            assertFalse(encoded.isReadable());
        } finally {
            encoded.release();
        }
    }

    private static ProtocolInfo<?> protocol() {
        return GameProtocols.CLIENTBOUND_TEMPLATE.bind(
                RegistryFriendlyByteBuf.decorator(RegistryAccess.EMPTY));
    }

    private static PacketDescriptor descriptor() {
        return new PacketDescriptor(
                TYPE_NAME,
                PacketPhase.PLAY,
                PacketDescriptor.Direction.CLIENTBOUND,
                Id130TickingStatePacketDefinition.PACKET_ID,
                PacketDisposition.STATEFUL,
                true,
                true,
                true,
                "paper-26.3/" + TYPE_NAME,
                PacketDescriptor.PlaybackScope.SAFE);
    }

    private static Paper26_3ReplayPacketRewriter rewriter() {
        return new Paper26_3ReplayPacketRewriter(
                new PlaybackIdentityContext(OBSERVER_ID, SESSION_ID),
                Set.of(OBSERVER_ID),
                Set.of(999));
    }

    /** Plays one recorded packet through the definition and returns what the viewer would get. */
    private static ClientboundTickingStatePacket rewrite(
            Id130TickingStatePacketDefinition definition,
            Paper26_3ReplayPacketRewriter rewriter,
            float rate,
            boolean frozen) {
        ProtocolInfo<?> protocol = protocol();
        ByteBuf wire = Unpooled.buffer();
        encode(protocol, wire, new ClientboundTickingStatePacket(rate, frozen));
        byte[] bytes = new byte[wire.readableBytes()];
        wire.getBytes(wire.readerIndex(), bytes);
        wire.release();
        PacketCodec<Object> codec = new PacketCodec<>() {
            @Override
            public EncodedPacket encode(Object packet) {
                throw new AssertionError("the definition encodes through the rewriter");
            }

            @Override
            public Object decode(RawPacketFrame ignored) {
                return new ClientboundTickingStatePacket(rate, frozen);
            }
        };
        PacketRewriteResult result = definition.handlePlayback(
                new RawPacketFrame(
                        0L, 0L, 0, PacketPhase.PLAY,
                        Id130TickingStatePacketDefinition.PACKET_ID, PacketPayload.copyOf(bytes)),
                descriptor(), codec, rewriter);
        assertEquals(PacketRewriteResult.Decision.SEND, result.decision());
        return assertInstanceOf(ClientboundTickingStatePacket.class, result.packet().orElseThrow());
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void encode(ProtocolInfo<?> protocol, ByteBuf buffer, Packet<?> packet) {
        ((StreamCodec) protocol.codec()).encode(buffer, packet);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static Packet<?> decode(ProtocolInfo<?> protocol, ByteBuf buffer) {
        return (Packet<?>) ((StreamCodec) protocol.codec()).decode(buffer);
    }

    private static int readVarInt(ByteBuf buffer) {
        int value = 0;
        int shift = 0;
        while (shift < 35) {
            int current = buffer.readUnsignedByte();
            value |= (current & 0x7F) << shift;
            if ((current & 0x80) == 0) {
                return value;
            }
            shift += 7;
        }
        throw new AssertionError("VarInt exceeds five bytes");
    }

    private static void writeVarInt(ByteBuf buffer, int value) {
        int remaining = value;
        while ((remaining & ~0x7F) != 0) {
            buffer.writeByte((remaining & 0x7F) | 0x80);
            remaining >>>= 7;
        }
        buffer.writeByte(remaining);
    }
}
