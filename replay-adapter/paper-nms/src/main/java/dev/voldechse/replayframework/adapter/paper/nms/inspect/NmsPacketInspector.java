package dev.voldechse.replayframework.adapter.paper.nms.inspect;

import dev.voldechse.replayframework.adapter.inspect.FieldWalker;
import dev.voldechse.replayframework.adapter.inspect.PacketInspector;
import dev.voldechse.replayframework.adapter.paper.nms.numbers.NmsPacketDecoder;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketField;
import dev.voldechse.replayframework.format.RawPacketFrame;
import java.util.Objects;
import net.minecraft.network.ProtocolInfo;
import net.minecraft.network.protocol.Packet;

/** Decodes recorded Paper packets as they were recorded and walks their fields. */
public final class NmsPacketInspector implements PacketInspector {

    private final ProtocolInfo<?> protocol;
    private final FieldWalker walker = new FieldWalker(NmsValueRules.all());

    /** @param protocol the PLAY clientbound protocol with the numbers of the recording */
    public NmsPacketInspector(ProtocolInfo<?> protocol) {
        this.protocol = Objects.requireNonNull(protocol, "protocol");
    }

    @Override
    public PacketField describe(RawPacketFrame frame) {
        Packet<?> packet = NmsPacketDecoder.read(protocol, frame);
        return walker.walk(packet.type().id().toString(), packet);
    }
}
