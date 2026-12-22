package dev.voldechse.replayframework.adapter.paper.nms.inspect;

import dev.voldechse.replayframework.adapter.inspect.FieldWalker;
import dev.voldechse.replayframework.adapter.inspect.PacketInspector;
import dev.voldechse.replayframework.adapter.paper.nms.checkpoint.NativePacketCodec;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketField;
import dev.voldechse.replayframework.format.RawPacketFrame;
import java.util.Objects;
import net.minecraft.network.protocol.Packet;

/** Decodes recorded Paper packets with the server's registries and walks their fields. */
public final class NmsPacketInspector implements PacketInspector {

    private final NativePacketCodec codec;
    private final FieldWalker walker = new FieldWalker(NmsValueRules.all());

    /**
     * Creates an inspector.
     *
     * @param codec a codec of its own, so that inspecting never delays checkpoints
     */
    public NmsPacketInspector(NativePacketCodec codec) {
        this.codec = Objects.requireNonNull(codec, "codec");
    }

    @Override
    public PacketField describe(RawPacketFrame frame) {
        Packet<?> packet = codec.decode(frame.packetId(), frame.payload().toByteArray());
        return walker.walk(packet.type().id().toString(), packet);
    }
}
