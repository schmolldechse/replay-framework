package dev.voldechse.replayframework.adapter.paper.nms.inspect;

import dev.voldechse.replayframework.adapter.inspect.FieldWalker;
import dev.voldechse.replayframework.adapter.inspect.PacketInspector;
import dev.voldechse.replayframework.adapter.paper.nms.content.NmsPacketDecoder;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketField;
import dev.voldechse.replayframework.format.RawPacketFrame;
import java.util.Objects;
import net.minecraft.network.protocol.Packet;

/** Decodes recorded Paper packets with the server's registries and walks their fields. */
public final class NmsPacketInspector implements PacketInspector {

    private final NmsPacketDecoder decoder;
    private final FieldWalker walker = new FieldWalker(NmsValueRules.all());

    /** @param decoder decodes recorded packets */
    public NmsPacketInspector(NmsPacketDecoder decoder) {
        this.decoder = Objects.requireNonNull(decoder, "decoder");
    }

    @Override
    public PacketField describe(RawPacketFrame frame) {
        Packet<?> packet = decoder.decode(frame);
        return walker.walk(packet.type().id().toString(), packet);
    }
}
