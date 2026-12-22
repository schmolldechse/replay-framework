package dev.voldechse.replayframework.adapter.paper.nms.checkpoint;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.IncompatibleAdapterException;
import dev.voldechse.replayframework.adapter.packet.PacketDisposition;
import dev.voldechse.replayframework.adapter.paper.checkpoint.CheckpointAssembler;
import dev.voldechse.replayframework.adapter.paper.checkpoint.PacketBlueprint;
import dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.NmsClientboundPacketCatalog;
import dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.PlayPackets;
import dev.voldechse.replayframework.adapter.paper.nms.protocol.NmsPacketRegistry;
import dev.voldechse.replayframework.adapter.paper.nms.release.NmsAdapterVersion;
import dev.voldechse.replayframework.adapter.paper.nms.release.PacketFixtures;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.checkpoint.PacketCheckpointFamily;
import dev.voldechse.replayframework.adapter.paper.protocol.PaperPacketRegistry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.protocol.game.ClientboundChangeDifficultyPacket;
import net.minecraft.network.protocol.game.GameProtocols;
import net.minecraft.world.Difficulty;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

final class NativePacketCodecTest {

    @BeforeAll
    static void bootstrapMinecraftRegistries() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    @Test
    void rejectsDeltaOnlyBorderCenterStateAsCheckpointPacket() {
        PaperPacketRegistry registry = NmsPacketRegistry.discover(new NmsAdapterVersion());
        PacketBlueprint blueprint = new PacketBlueprint(
                "play.clientbound.minecraft:set_border_center",
                PacketCheckpointFamily.GLOBAL_STATE,
                "minecraft:world",
                "global",
                borderCenter());
        NativePacketCodec codec = NativePacketCodec.forTesting(
                registry, NmsClientboundPacketCatalog.catalog(),
                GameProtocols.CLIENTBOUND_TEMPLATE.bind(
                        net.minecraft.network.RegistryFriendlyByteBuf.decorator(RegistryAccess.EMPTY)));

        assertThrows(IncompatibleAdapterException.class, () -> codec.encode(blueprint));
        codec.close();
    }

    @Test
    void encodesImplementedEntityPositionSyncState() {
        PaperPacketRegistry registry = NmsPacketRegistry.discover(new NmsAdapterVersion());
        NativePacketCodec codec = NativePacketCodec.forTesting(
                registry, NmsClientboundPacketCatalog.catalog(),
                GameProtocols.CLIENTBOUND_TEMPLATE.bind(
                        net.minecraft.network.RegistryFriendlyByteBuf.decorator(RegistryAccess.EMPTY)));
        var encoded = codec.encodeState(
                PacketFixtures.positionSync(42, new net.minecraft.world.phys.Vec3(1.25, 64.0, -2.5), 90.0F, 15.0F, true));

        assertEquals(PlayPackets.id("minecraft:entity_position_sync"), encoded.packetId());
        assertEquals("play.clientbound.minecraft:entity_position_sync", encoded.descriptor().typeName());
        assertEquals(
                PacketDisposition.STATEFUL,
                encoded.descriptor().disposition());
        assertTrue(encoded.descriptor().checkpointRelevant());
    }

    @Test
    void encodesAnArmSwingAsEphemeralAndRejectsChat() {
        PaperPacketRegistry registry = NmsPacketRegistry.discover(new NmsAdapterVersion());
        NativePacketCodec codec = NativePacketCodec.forTesting(
                registry, NmsClientboundPacketCatalog.catalog(),
                GameProtocols.CLIENTBOUND_TEMPLATE.bind(
                        net.minecraft.network.RegistryFriendlyByteBuf.decorator(RegistryAccess.EMPTY)));
        var swing = PacketFixtures.armSwing(42);

        var encoded = codec.encodeState(swing);

        assertEquals("play.clientbound." + swing.type().id(), encoded.descriptor().typeName());
        assertEquals(
                PacketDisposition.EPHEMERAL,
                encoded.descriptor().disposition());
        // CONFIGURABLE chat is never sampled entity state.
        assertThrows(IncompatibleAdapterException.class, () -> codec.encodeState(
                new net.minecraft.network.protocol.game.ClientboundSystemChatPacket(
                        net.minecraft.network.chat.Component.literal("chat"), false)));
    }

    /**
     * The sampled inventory packets are of types capture does not take from
     * traffic, so what records them must not ask that rule.
     */
    @Test
    void encodesSampledInventoryStateThatIsNotTakenFromTraffic() {
        PaperPacketRegistry registry = NmsPacketRegistry.discover(new NmsAdapterVersion());
        NativePacketCodec codec = NativePacketCodec.forTesting(
                registry, NmsClientboundPacketCatalog.catalog(),
                GameProtocols.CLIENTBOUND_TEMPLATE.bind(
                        net.minecraft.network.RegistryFriendlyByteBuf.decorator(RegistryAccess.EMPTY)));
        var empty = net.minecraft.world.item.ItemStack.EMPTY;

        for (net.minecraft.network.protocol.Packet<?> packet : java.util.List.of(
                new net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket(
                        0, 1, java.util.List.of(empty), empty),
                new net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket(0, 1, 36, empty),
                new net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket(2))) {
            var descriptor = codec.encodeState(packet).descriptor();

            assertEquals(
                    PacketDisposition.STATEFUL,
                    descriptor.disposition(),
                    descriptor.typeName());
            assertTrue(descriptor.replayable(), descriptor.typeName());
            assertFalse(descriptor.capturedFromTraffic(), descriptor.typeName());
        }
        codec.close();
    }

    @Test
    void rejectsDescriptorMismatchAndClosedCodec() {
        PaperPacketRegistry registry = NmsPacketRegistry.discover(new NmsAdapterVersion());
        NativePacketCodec codec = NativePacketCodec.forTesting(
                registry, NmsClientboundPacketCatalog.catalog(),
                GameProtocols.CLIENTBOUND_TEMPLATE.bind(
                        net.minecraft.network.RegistryFriendlyByteBuf.decorator(RegistryAccess.EMPTY)));
        PacketBlueprint wrongDescriptor =
                new PacketBlueprint(
                        "play.clientbound.minecraft:set_time",
                        PacketCheckpointFamily.GLOBAL_STATE,
                        "minecraft:world",
                        "global",
                        new ClientboundChangeDifficultyPacket(Difficulty.NORMAL, false));

        assertThrows(IncompatibleAdapterException.class, () -> codec.encode(wrongDescriptor));
        codec.close();
        assertThrows(IllegalStateException.class, () -> codec.encode(wrongDescriptor));
    }

    @Test
    void acceptsEveryCheckpointRelevantDescriptorFromTheLiveRegistry() {
        PaperPacketRegistry registry = NmsPacketRegistry.discover(new NmsAdapterVersion());

        new CheckpointAssembler(
                registry,
                NmsClientboundPacketCatalog.catalog(),
                NmsTestSnapshotSource.of(NmsTestSnapshotSource.snapshot(java.util.List.of())),
                ignored -> null,
                Runnable::run);
    }

    private static net.minecraft.network.protocol.game.ClientboundSetBorderCenterPacket borderCenter() {
        var border = new net.minecraft.world.level.border.WorldBorder();
        border.setCenter(32.0, -16.0);
        return new net.minecraft.network.protocol.game.ClientboundSetBorderCenterPacket(border);
    }

}
