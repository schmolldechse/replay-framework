package dev.voldechse.replayframework.adapter.paper.nms.content;

import dev.voldechse.replayframework.adapter.paper.nms.protocol.NmsPlayProtocol;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.RawPacketFrame;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.ProtocolInfo;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.VarInt;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.GameProtocols;

/** Packets as a recording holds them, encoded with the built-in registries. */
final class RecordedPackets {

    private final ProtocolInfo<?> protocol;

    /** Bootstraps Minecraft and binds its play protocol. */
    RecordedPackets() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        protocol = NmsPlayProtocol.requireClientbound(GameProtocols.CLIENTBOUND_TEMPLATE.bind(
                RegistryFriendlyByteBuf.decorator(RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY))));
    }

    ProtocolInfo<?> protocol() {
        return protocol;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    RawPacketFrame frame(Packet<?> packet) {
        ByteBuf buffer = Unpooled.buffer();
        try {
            ((StreamCodec) protocol.codec()).encode(buffer, packet);
            int id = VarInt.read(buffer);
            return RawPacketFrame.untimed(id, PacketPayload.copyOf(ByteBufUtil.getBytes(buffer)));
        } finally {
            buffer.release();
        }
    }
}
