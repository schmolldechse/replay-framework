package dev.voldechse.replayframework.adapter.paper.nms.numbers;

import dev.voldechse.replayframework.adapter.paper.nms.protocol.NmsPacketRegistry;
import dev.voldechse.replayframework.adapter.paper.nms.protocol.NmsPlayProtocol;
import dev.voldechse.replayframework.adapter.paper.nms.release.NmsAdapterVersion;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.manifest.PayloadNumbers;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.ProtocolInfo;
import net.minecraft.network.VarInt;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.Packet;

/** Packets as a recording of this server holds them, encoded with the built-in registries. */
public final class RecordedPackets {

    private final RegistryAccess registries;
    private final ProtocolInfo<?> protocol;
    private final NmsPacketDecoder decoder;

    /** Bootstraps Minecraft and binds its play protocol. */
    public RecordedPackets() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        protocol = NmsPlayProtocol.clientbound(registries);
        PayloadNumbers numbers = ServerNumbers.of(NmsPacketRegistry.discover(new NmsAdapterVersion()), registries);
        decoder = new NmsPacketDecoder(registries, RecordedRegistries.shown(registries, numbers, missing -> {
            throw new AssertionError("the server has everything it recorded");
        }), numbers);
    }

    public RegistryAccess registries() {
        return registries;
    }

    public ProtocolInfo<?> protocol() {
        return protocol;
    }

    public NmsPacketDecoder decoder() {
        return decoder;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public RawPacketFrame frame(Packet<?> packet) {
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
