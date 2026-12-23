package dev.voldechse.replayframework.adapter.paper.nms.playback;

import dev.voldechse.replayframework.adapter.codec.PacketCodec;
import dev.voldechse.replayframework.adapter.packet.PacketRegistry;
import dev.voldechse.replayframework.adapter.paper.nms.capture.PaperConnectionAccessor;
import dev.voldechse.replayframework.adapter.paper.nms.numbers.NmsPacketDecoder;
import dev.voldechse.replayframework.format.RawPacketFrame;
import java.util.Objects;

/** Encodes packets for one viewer's connection; recorded ones are decoded as for every reader. */
final class NmsPacketCodec implements PacketCodec<Object> {
    private final PaperConnectionAccessor accessor;
    private final PaperConnectionAccessor.ConnectionHandle connection;
    private final PacketRegistry registry;
    private final NmsPacketDecoder decoder;

    NmsPacketCodec(
            PaperConnectionAccessor accessor,
            PaperConnectionAccessor.ConnectionHandle connection,
            PacketRegistry registry,
            NmsPacketDecoder decoder) {
        this.accessor = Objects.requireNonNull(accessor, "accessor");
        this.connection = Objects.requireNonNull(connection, "connection");
        this.registry = Objects.requireNonNull(registry, "registry");
        this.decoder = Objects.requireNonNull(decoder, "decoder");
    }

    @Override
    public EncodedPacket encode(Object packet) {
        return accessor.inspectAndEncode(
                connection, packet, registry);
    }

    @Override
    public Object decode(RawPacketFrame frame) {
        return decoder.decode(frame);
    }
}
