package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.entity.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.IncompatibleAdapterException;
import dev.voldechse.replayframework.adapter.codec.PacketCodec;
import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.packet.PacketDisposition;
import dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.NmsClientboundPacketCatalog;
import dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.PlayPackets;
import dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.entity.EntityPacketDefinitions;
import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.nms.protocol.NmsPacketRegistry;
import dev.voldechse.replayframework.adapter.paper.nms.release.NmsAdapterVersion;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.rewrite.PacketRewriteResult;
import dev.voldechse.replayframework.adapter.playback.PlaybackIdentityContext;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.PacketPhase;
import dev.voldechse.replayframework.format.RawPacketFrame;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.ProtocolInfo;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.GameProtocols;
import net.minecraft.network.protocol.game.VecDelta;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

final class MoveEntityPosRotPacketDefinitionTest {

    private static final int PACKET_ID = PlayPackets.id(MoveEntityPosRotPacketDefinition.IDENTIFIER);
    private static final String TYPE_NAME = "play.clientbound.minecraft:move_entity_pos_rot";
    private static final UUID OBSERVER_ID =
            UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID SESSION_ID =
            UUID.fromString("00000000-0000-0000-0000-000000000002");

    @BeforeAll
    static void bootstrapMinecraftRegistries() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    @Test
    void classifiesRelativeMovementAsEphemeralIdentityBearingTimelineData() {
        var definition = new MoveEntityPosRotPacketDefinition();

        assertEquals(
                "minecraft:move_entity_pos_rot",
                MoveEntityPosRotPacketDefinition.IDENTIFIER);
        assertEquals(TYPE_NAME, definition.typeName());
        assertEquals(PacketDisposition.STATEFUL, definition.classification().disposition());
        assertTrue(definition.captureDisposition().captures());
        assertTrue(definition.classification().replayable());
        assertTrue(definition.classification().checkpointRelevant());
        assertEquals(
                PacketDescriptor.PlaybackScope.REWRITE_IDENTITIES,
                definition.classification().playbackScope());
    }

    @Test
    void registersExactlyOnceInEntityDomainCatalogAndPaperRegistry() {
        var domainMatches = EntityPacketDefinitions.definitions().stream()
                .filter(definition -> TYPE_NAME.equals(definition.typeName()))
                .toList();
        var catalogMatches = NmsClientboundPacketCatalog.catalog().definitions().stream()
                .filter(definition -> TYPE_NAME.equals(definition.typeName()))
                .toList();

        assertEquals(1, domainMatches.size());
        assertInstanceOf(MoveEntityPosRotPacketDefinition.class, domainMatches.getFirst());
        assertEquals(1, catalogMatches.size());
        assertInstanceOf(MoveEntityPosRotPacketDefinition.class, catalogMatches.getFirst());

        var registryDescriptor = NmsPacketRegistry.discover(new NmsAdapterVersion())
                .find(PacketPhase.PLAY, PacketDescriptor.Direction.CLIENTBOUND, PACKET_ID)
                .orElseThrow();
        assertEquals(TYPE_NAME, registryDescriptor.typeName());
        assertEquals(PacketDisposition.STATEFUL, registryDescriptor.disposition());
        assertTrue(registryDescriptor.capturedFromTraffic());
        assertTrue(registryDescriptor.replayable());
        assertTrue(registryDescriptor.checkpointRelevant());
        assertEquals(
                PacketDescriptor.PlaybackScope.REWRITE_IDENTITIES,
                registryDescriptor.playbackScope());
    }

    @Test
    void rewritesOnlyEntityIdAndPreservesEveryMovementAndGroundField() {
        var definition = new MoveEntityPosRotPacketDefinition();
        var context = rewriter();
        int mappedEntityId = context.mapEntityId(300);
        short[][] deltas = {
            {Short.MIN_VALUE, (short) 0, Short.MAX_VALUE},
            {(short) -1, (short) 1, (short) -4096},
            {(short) 4096, Short.MAX_VALUE, Short.MIN_VALUE}
        };
        byte[][] rotations = {
            {Byte.MIN_VALUE, Byte.MAX_VALUE},
            {(byte) -1, (byte) 0},
            {(byte) 0, (byte) 1},
            {(byte) 1, (byte) -1}
        };

        for (boolean onGround : new boolean[] {false, true}) {
            for (short[] delta : deltas) {
                for (byte[] rotation : rotations) {
                    var original = packet(
                            300,
                            delta[0],
                            delta[1],
                            delta[2],
                            rotation[0],
                            rotation[1],
                            onGround);
                    MoveEntityPosRotPacketDefinition.Value read = definition.read(original);
                    assertEquals(300, read.entityId());
                    assertEquals(delta[0], linear(read.delta()).xa());
                    assertEquals(delta[1], linear(read.delta()).ya());
                    assertEquals(delta[2], linear(read.delta()).za());
                    assertEquals(rotation[0], read.yRot());
                    assertEquals(rotation[1], read.xRot());
                    assertEquals(onGround, read.onGround());

                    MoveEntityPosRotPacketDefinition.Value rewritten = definition
                            .rewrite(read, context)
                            .value()
                            .orElseThrow();
                    assertEquals(mappedEntityId, rewritten.entityId());
                    assertEquals(delta[0], linear(rewritten.delta()).xa());
                    assertEquals(delta[1], linear(rewritten.delta()).ya());
                    assertEquals(delta[2], linear(rewritten.delta()).za());
                    assertEquals(rotation[0], rewritten.yRot());
                    assertEquals(rotation[1], rewritten.xRot());
                    assertEquals(onGround, rewritten.onGround());

                    ClientboundMoveEntityPacket.PosRot rebuilt = definition.rebuild(rewritten);
                    assertEquals(
                            new WireFields(
                                    mappedEntityId,
                                    delta[0],
                                    delta[1],
                                    delta[2],
                                    rotation[0],
                                    rotation[1],
                                    onGround),
                            readWireFields(rebuilt));
                }
            }
        }

        assertNotEquals(300, mappedEntityId);
    }

    @Test
    void preservesEveryPossibleSignedRotationByte() {
        var definition = new MoveEntityPosRotPacketDefinition();
        for (int rawRotation = Byte.MIN_VALUE; rawRotation <= Byte.MAX_VALUE; rawRotation++) {
            byte yRot = (byte) rawRotation;
            byte xRot = (byte) ~rawRotation;
            boolean onGround = (rawRotation & 1) == 0;
            var original = packet(300, (short) -1, (short) 0, (short) 1, yRot, xRot, onGround);

            var read = definition.read(original);
            assertEquals(yRot, read.yRot());
            assertEquals(xRot, read.xRot());
            assertEquals(
                    new WireFields(300, (short) -1, (short) 0, (short) 1, yRot, xRot, onGround),
                    readWireFields(definition.rebuild(read)));
        }
    }

    @Test
    void playbackRewritesAndEncodesTheRebuiltMovementPacket() {
        var definition = new MoveEntityPosRotPacketDefinition();
        var context = rewriter();
        var original = packet(
                401,
                Short.MIN_VALUE,
                (short) 1234,
                Short.MAX_VALUE,
                Byte.MIN_VALUE,
                Byte.MAX_VALUE,
                true);
        PacketRewriteResult result = definition.handlePlayback(
                frame(), descriptor(), codec(original), context);

        assertEquals(PacketRewriteResult.Decision.SEND, result.decision());
        ClientboundMoveEntityPacket.PosRot rewritten = assertInstanceOf(
                ClientboundMoveEntityPacket.PosRot.class, result.packet().orElseThrow());
        assertEquals(
                new WireFields(
                        context.mapEntityId(401),
                        Short.MIN_VALUE,
                        (short) 1234,
                        Short.MAX_VALUE,
                        Byte.MIN_VALUE,
                        Byte.MAX_VALUE,
                        true),
                readWireFields(rewritten));
        assertEquals(PACKET_ID, definition.encode(rewritten, descriptor(), codec(rewritten)).packetId());
    }

    @Test
    void validatesDescriptorBeforePlaybackAndEncode() {
        var definition = new MoveEntityPosRotPacketDefinition();
        ClientboundMoveEntityPacket.PosRot original =
                packet(402, (short) 1, (short) 2, (short) 3, (byte) 4, (byte) 5, false);

        assertThrows(NullPointerException.class, () ->
                definition.handlePlayback(null, descriptor(), codec(original), rewriter()));
        assertThrows(IncompatibleAdapterException.class, () -> definition.handlePlayback(
                frame(),
                descriptor(PACKET_ID + 1, true, PacketDescriptor.PlaybackScope.REWRITE_IDENTITIES),
                codec(original),
                rewriter()));
        assertThrows(IncompatibleAdapterException.class, () -> definition.handlePlayback(
                frame(),
                descriptor(PACKET_ID, true, PacketDescriptor.PlaybackScope.SAFE),
                codec(original),
                rewriter()));
        assertThrows(IncompatibleAdapterException.class, () -> definition.encode(
                original,
                descriptor(PACKET_ID, false, PacketDescriptor.PlaybackScope.REWRITE_IDENTITIES),
                codec(original)));
    }

    @Test
    void nativeProtocolUsesIdFiftyFiveAndEncodesRotationsAfterTheDelta() {
        ProtocolInfo<?> protocol = protocol();
        ClientboundMoveEntityPacket.PosRot expected = packet(
                300,
                Short.MIN_VALUE,
                (short) 1234,
                Short.MAX_VALUE,
                Byte.MIN_VALUE,
                Byte.MAX_VALUE,
                true);
        ByteBuf encoded = encodePacket(protocol, expected);
        try {
            ByteBuf wire = encoded.duplicate();
            assertEquals(PACKET_ID, readVarInt(wire));
            assertEquals(300, readVarInt(wire));
            // Paper 26.3: packed ground flag and step count, the delta, then both rotations.
            int stepCount = expected.getPositionDelta().stepCount();
            assertEquals(1 | (stepCount << 1), readVarInt(wire));
            int end = wire.writerIndex();
            assertEquals(Byte.MIN_VALUE, wire.getByte(end - 2));
            assertEquals(Byte.MAX_VALUE, wire.getByte(end - 1));

            ClientboundMoveEntityPacket.PosRot decoded = assertInstanceOf(
                    ClientboundMoveEntityPacket.PosRot.class, decode(protocol, encoded));
            assertEquals(
                    new WireFields(
                            300,
                            Short.MIN_VALUE,
                            (short) 1234,
                            Short.MAX_VALUE,
                            Byte.MIN_VALUE,
                            Byte.MAX_VALUE,
                            true),
                    readWireFields(decoded));
            assertFalse(encoded.isReadable());
        } finally {
            encoded.release();
        }
    }

    @Test
    void nativeProtocolRejectsEveryTruncatedPacketBodyPrefix() {
        ProtocolInfo<?> protocol = protocol();
        assertMalformed(protocol, new byte[0]);

        ByteBuf complete = encodePacket(
                protocol,
                packet(300, (short) 1, (short) 2, (short) 3, (byte) 4, (byte) 5, true));
        try {
            ByteBuf wire = complete.duplicate();
            assertEquals(PACKET_ID, readVarInt(wire));
            byte[] payload = new byte[wire.readableBytes()];
            wire.readBytes(payload);
            for (int length = 0; length < payload.length; length++) {
                assertMalformed(protocol, java.util.Arrays.copyOf(payload, length));
            }
        } finally {
            complete.release();
        }
    }

    private static ClientboundMoveEntityPacket.PosRot packet(
            int entityId,
            short deltaX,
            short deltaY,
            short deltaZ,
            byte yRot,
            byte xRot,
            boolean onGround) {
        return new ClientboundMoveEntityPacket.PosRot(
                entityId, new VecDelta.Linear(deltaX, deltaY, deltaZ), yRot, xRot, onGround);
    }

    private static VecDelta.Linear linear(VecDelta delta) {
        return assertInstanceOf(VecDelta.Linear.class, delta);
    }

    private static WireFields readWireFields(ClientboundMoveEntityPacket.PosRot packet) {
        ByteBuf buffer = Unpooled.buffer();
        try {
            ClientboundMoveEntityPacket.PosRot.STREAM_CODEC.encode(
                    new FriendlyByteBuf(buffer), packet);
            int entityId = readVarInt(buffer);
            int properties = readVarInt(buffer);
            VecDelta.Linear delta = linear(packet.getPositionDelta());
            int end = buffer.writerIndex();
            return new WireFields(
                    entityId,
                    delta.xa(),
                    delta.ya(),
                    delta.za(),
                    buffer.getByte(end - 2),
                    buffer.getByte(end - 1),
                    (properties & 1) != 0);
        } finally {
            buffer.release();
        }
    }

    private static ByteBuf encodePacket(ProtocolInfo<?> protocol, Packet<?> packet) {
        ByteBuf buffer = Unpooled.buffer();
        try {
            encode(protocol, buffer, packet);
            return buffer;
        } catch (RuntimeException | Error failure) {
            buffer.release();
            throw failure;
        }
    }

    private static ProtocolInfo<?> protocol() {
        return GameProtocols.CLIENTBOUND_TEMPLATE.bind(
                RegistryFriendlyByteBuf.decorator(RegistryAccess.EMPTY));
    }

    private static NmsReplayPacketRewriter rewriter() {
        return new NmsReplayPacketRewriter(
                NmsClientboundPacketCatalog.catalog(),
                new PlaybackIdentityContext(OBSERVER_ID, SESSION_ID),
                Set.of(OBSERVER_ID),
                Set.of(999), () -> Vec3.ZERO);
    }

    private static PacketDescriptor descriptor() {
        return descriptor(
                PACKET_ID,
                true,
                PacketDescriptor.PlaybackScope.REWRITE_IDENTITIES);
    }

    private static PacketDescriptor descriptor(
            int packetId,
            boolean replayable,
            PacketDescriptor.PlaybackScope scope) {
        return new PacketDescriptor(
                TYPE_NAME,
                PacketPhase.PLAY,
                PacketDescriptor.Direction.CLIENTBOUND,
                packetId,
                PacketDisposition.EPHEMERAL,
                true,
                replayable,
                false,
                scope);
    }

    private static RawPacketFrame frame() {
        return RawPacketFrame.untimed(PACKET_ID, PacketPayload.copyOf(new byte[] {1}));
    }

    private static PacketCodec<Object> codec(ClientboundMoveEntityPacket.PosRot decoded) {
        return new PacketCodec<>() {
            @Override
            public EncodedPacket encode(Object packet) {
                assertInstanceOf(ClientboundMoveEntityPacket.PosRot.class, packet);
                return new EncodedPacket(
                        PacketPhase.PLAY,
                        PacketDescriptor.Direction.CLIENTBOUND,
                        PACKET_ID,
                        PacketPayload.copyOf(new byte[0]));
            }

            @Override
            public Object decode(RawPacketFrame ignored) {
                return decoded;
            }
        };
    }

    private static void assertMalformed(ProtocolInfo<?> protocol, byte[] payload) {
        ByteBuf input = Unpooled.buffer();
        try {
            writeVarInt(input, PACKET_ID);
            input.writeBytes(payload);
            assertThrows(RuntimeException.class, () -> decode(protocol, input));
        } finally {
            input.release();
        }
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

    private record WireFields(
            int entityId,
            short deltaX,
            short deltaY,
            short deltaZ,
            byte yRot,
            byte xRot,
            boolean onGround) {}
}
