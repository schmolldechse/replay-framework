package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.world.block;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.packet.PacketDisposition;
import dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.NmsClientboundPacketCatalog;
import dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.PlayPackets;
import dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.world.WorldPacketDefinitions;
import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.nms.protocol.NmsPacketRegistry;
import dev.voldechse.replayframework.adapter.paper.nms.release.NmsAdapterVersion;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.capture.PacketDistribution;
import dev.voldechse.replayframework.adapter.playback.PlaybackIdentityContext;
import dev.voldechse.replayframework.format.PacketPhase;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.ProtocolInfo;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.VarInt;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundAddTransientBlockPacket;
import net.minecraft.network.protocol.game.GameProtocols;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

final class AddTransientBlockPacketDefinitionTest {

    private static final int PACKET_ID = PlayPackets.id(AddTransientBlockPacketDefinition.IDENTIFIER);
    private static final String TYPE_NAME = "play.clientbound.minecraft:add_transient_block";
    private static final UUID OBSERVER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID SESSION_ID = UUID.fromString("00000000-0000-0000-0000-000000000002");

    @BeforeAll
    static void bootstrapMinecraftRegistries() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    @Test
    void classifiesTheTransientBlockAsAnEphemeralSafeEffect() {
        var definition = new AddTransientBlockPacketDefinition();

        assertEquals(TYPE_NAME, definition.typeName());
        assertEquals(PacketDisposition.EPHEMERAL, definition.classification().disposition());
        assertTrue(definition.classification().replayable());
        assertFalse(definition.classification().checkpointRelevant());
        assertEquals(PacketDescriptor.PlaybackScope.SAFE, definition.classification().playbackScope());
        assertEquals(PacketDistribution.BROADCAST, definition.distribution());
    }

    @Test
    void registersExactlyOnceInWorldDomainCatalogAndPaperRegistry() {
        assertEquals(1, WorldPacketDefinitions.definitions().stream()
                .filter(definition -> TYPE_NAME.equals(definition.typeName()))
                .count());
        assertInstanceOf(
                AddTransientBlockPacketDefinition.class,
                NmsClientboundPacketCatalog.catalog().require(TYPE_NAME));
        var descriptor = NmsPacketRegistry.discover(new NmsAdapterVersion())
                .find(PacketPhase.PLAY, PacketDescriptor.Direction.CLIENTBOUND, PACKET_ID)
                .orElseThrow();
        assertEquals(TYPE_NAME, descriptor.typeName());
    }

    @Test
    void replaysTheEffectUnchanged() {
        var definition = new AddTransientBlockPacketDefinition();
        var position = new BlockPos(-7, 81, 12);
        var original = new ClientboundAddTransientBlockPacket(position, Blocks.SAND.defaultBlockState());

        var rewritten = definition.rewrite(definition.read(original), rewriter()).value().orElseThrow();
        ClientboundAddTransientBlockPacket rebuilt = definition.rebuild(rewritten);
        assertEquals(position, rebuilt.getPos());
        assertEquals(Blocks.SAND.defaultBlockState(), rebuilt.getBlockState());
    }

    @Test
    void nativeProtocolRoundTripsPositionAndState() {
        ProtocolInfo<?> protocol = GameProtocols.CLIENTBOUND_TEMPLATE.bind(
                RegistryFriendlyByteBuf.decorator(RegistryAccess.EMPTY));
        var original = new ClientboundAddTransientBlockPacket(
                new BlockPos(3, -60, 9), Blocks.GRAVEL.defaultBlockState());
        ByteBuf encoded = Unpooled.buffer();
        try {
            encode(protocol, encoded, original);
            assertEquals(PACKET_ID, VarInt.read(encoded.duplicate()));

            var decoded = assertInstanceOf(
                    ClientboundAddTransientBlockPacket.class, decode(protocol, encoded));
            assertEquals(original.getPos(), decoded.getPos());
            assertEquals(original.getBlockState(), decoded.getBlockState());
            assertFalse(encoded.isReadable());
        } finally {
            encoded.release();
        }
    }

    private static NmsReplayPacketRewriter rewriter() {
        return new NmsReplayPacketRewriter(
                NmsClientboundPacketCatalog.catalog(),
                new PlaybackIdentityContext(OBSERVER_ID, SESSION_ID),
                Set.of(OBSERVER_ID),
                Set.of(999), () -> Vec3.ZERO);
    }

    private static PacketDescriptor descriptor() {
        return new PacketDescriptor(
                TYPE_NAME,
                PacketPhase.PLAY,
                PacketDescriptor.Direction.CLIENTBOUND,
                PACKET_ID,
                PacketDisposition.EPHEMERAL,
                true,
                true,
                false,
                PacketDescriptor.PlaybackScope.SAFE);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void encode(ProtocolInfo<?> protocol, ByteBuf buffer, Packet<?> packet) {
        ((StreamCodec) protocol.codec()).encode(buffer, packet);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static Packet<?> decode(ProtocolInfo<?> protocol, ByteBuf buffer) {
        return (Packet<?>) ((StreamCodec) protocol.codec()).decode(buffer);
    }
}
