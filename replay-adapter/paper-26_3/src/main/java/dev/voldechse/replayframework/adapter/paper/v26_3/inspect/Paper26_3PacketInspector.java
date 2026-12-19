package dev.voldechse.replayframework.adapter.paper.v26_3.inspect;

import dev.voldechse.replayframework.adapter.inspect.FieldWalker;
import dev.voldechse.replayframework.adapter.inspect.PacketInspector;
import dev.voldechse.replayframework.adapter.paper.v26_3.checkpoint.Paper26_3NativePacketCodec;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketField;
import dev.voldechse.replayframework.format.PacketPhase;
import dev.voldechse.replayframework.format.RawPacketFrame;
import java.util.Objects;
import net.minecraft.network.protocol.Packet;

/** Decodes recorded Paper 26.3 packets with the server's registries and walks their fields. */
public final class Paper26_3PacketInspector implements PacketInspector {

    private final Paper26_3NativePacketCodec codec;
    private final FieldWalker walker = new FieldWalker(Paper26_3ValueRules.all());

    /**
     * Creates an inspector.
     *
     * @param codec a codec of its own, so that inspecting never delays checkpoints
     */
    public Paper26_3PacketInspector(Paper26_3NativePacketCodec codec) {
        this.codec = Objects.requireNonNull(codec, "codec");
    }

    @Override
    public PacketField describe(RawPacketFrame frame) {
        if (frame.phase() != PacketPhase.PLAY) {
            throw new IllegalArgumentException("only PLAY packets can be decoded");
        }
        Packet<?> packet = codec.decode(frame.packetId(), frame.payload().toByteArray());
        return walker.walk(packet.type().id().toString(), packet);
    }
}
