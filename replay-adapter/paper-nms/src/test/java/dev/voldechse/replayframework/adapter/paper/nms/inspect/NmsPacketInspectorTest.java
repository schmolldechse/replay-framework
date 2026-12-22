package dev.voldechse.replayframework.adapter.paper.nms.inspect;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.paper.nms.checkpoint.NativePacketCodec;
import dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.NmsClientboundPacketCatalog;
import dev.voldechse.replayframework.adapter.paper.nms.protocol.NmsPacketRegistry;
import dev.voldechse.replayframework.adapter.paper.nms.release.NmsAdapterVersion;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketField;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.RawPacketFrame;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import java.util.Arrays;
import java.util.function.Consumer;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.ProtocolInfo;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.VarInt;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.network.protocol.game.GameProtocols;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class NmsPacketInspectorTest {

    private static ProtocolInfo<?> protocol;
    private static NmsPacketInspector inspector;

    @BeforeAll
    static void bootstrap() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        protocol = GameProtocols.CLIENTBOUND_TEMPLATE.bind(RegistryFriendlyByteBuf.decorator(
                RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY)));
        inspector = new NmsPacketInspector(
                NativePacketCodec.forTesting(
                        NmsPacketRegistry.discover(new NmsAdapterVersion()),
                        NmsClientboundPacketCatalog.catalog(),
                        protocol));
    }

    @Test
    void showsTheTextOfAChatMessage() {
        PacketField packet = inspector.describe(frame(
                new ClientboundSystemChatPacket(Component.literal("hello world"), false)));

        assertEquals("minecraft:system_chat", packet.name());
        assertTrue(flatten(packet).contains("text=hello world"), flatten(packet));
    }

    @Test
    void showsEntityMetadataValues() {
        PacketField packet = inspector.describe(frame("set_entity_data", payload -> {
            VarInt.write(payload, 42);
            payload.writeByte(1);
            VarInt.write(payload, EntityDataSerializers.getSerializedId(EntityDataSerializers.INT));
            VarInt.write(payload, 300);
            payload.writeByte(0xFF);
        }));

        String tree = flatten(packet);
        assertTrue(tree.contains("id=42"), tree);
        assertTrue(tree.contains("value=300"), tree);
    }

    @Test
    void namesItemsByTheirKey() {
        var holder = Items.TNT.builtInRegistryHolder();
        if (!holder.areComponentsBound()) {
            holder.bindComponents(DataComponentMap.EMPTY);
        }
        PacketField packet = inspector.describe(frame("set_cursor_item", payload -> {
            VarInt.write(payload, 3);
            VarInt.write(payload, BuiltInRegistries.ITEM.getId(Items.TNT));
            VarInt.write(payload, 0);
            VarInt.write(payload, 0);
        }));

        String tree = flatten(packet);
        assertTrue(tree.contains("item=minecraft:tnt"), tree);
        assertTrue(tree.contains("count=3"), tree);
    }

    @Test
    void rejectsAPayloadThatDoesNotFit() {
        RawPacketFrame whole = frame(new ClientboundSystemChatPacket(Component.literal("x"), false));
        RawPacketFrame longer = RawPacketFrame.untimed(
                whole.packetId(), PacketPayload.copyOf(Arrays.copyOf(whole.payload().toByteArray(), whole.payload().length() + 1)));

        assertThrows(RuntimeException.class, () -> inspector.describe(longer));
    }

    /** A frame with a hand-written payload, for packets that Paper encodes only on a running server. */
    private static RawPacketFrame frame(String name, Consumer<ByteBuf> body) {
        int id = NmsPacketRegistry.discover(new NmsAdapterVersion()).descriptors().stream()
                .filter(packet -> packet.typeName().equals("play.clientbound.minecraft:" + name))
                .findFirst()
                .orElseThrow()
                .packetId();
        ByteBuf buffer = Unpooled.buffer();
        try {
            body.accept(buffer);
            return RawPacketFrame.untimed(id, PacketPayload.copyOf(ByteBufUtil.getBytes(buffer)));
        } finally {
            buffer.release();
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static RawPacketFrame frame(Packet<?> packet) {
        ByteBuf buffer = Unpooled.buffer();
        try {
            ((StreamCodec) protocol.codec()).encode(buffer, packet);
            int id = VarInt.read(buffer);
            return RawPacketFrame.untimed(id, PacketPayload.copyOf(ByteBufUtil.getBytes(buffer)));
        } finally {
            buffer.release();
        }
    }

    private static String flatten(PacketField field) {
        StringBuilder text = new StringBuilder(field.name());
        field.value().ifPresent(value -> text.append('=').append(value));
        field.children().forEach(child -> text.append("; ").append(flatten(child)));
        return text.toString();
    }
}
