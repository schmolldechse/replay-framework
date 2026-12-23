package dev.voldechse.replayframework.adapter.paper.nms.content;

import dev.voldechse.replayframework.adapter.IncompatibleAdapterException;
import dev.voldechse.replayframework.adapter.paper.nms.protocol.NmsPlayProtocol;
import dev.voldechse.replayframework.format.RawPacketFrame;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.network.ProtocolInfo;
import net.minecraft.network.VarInt;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.Packet;

/**
 * Decodes recorded packets with the server's registries. Every reader of an
 * adapter shares the one decoder: playback, recorded content and packet
 * inspection.
 *
 * <p>It is thread-safe without a lock. The bound protocol is immutable, and
 * its packet codecs are the constants all player connections of the server
 * use at the same time.</p>
 */
public final class NmsPacketDecoder {

    private final ProtocolInfo<?> protocol;

    /** @param protocol the PLAY clientbound protocol, bound to the server's registries */
    public NmsPacketDecoder(ProtocolInfo<?> protocol) {
        this.protocol = NmsPlayProtocol.requireClientbound(protocol);
    }

    /**
     * Decodes one frame.
     *
     * @param frame a recorded PLAY clientbound packet
     * @return the native packet
     * @throws IncompatibleAdapterException when the payload is not such a packet
     */
    public Packet<?> decode(RawPacketFrame frame) {
        ByteBuf buffer = Unpooled.buffer();
        try {
            VarInt.write(buffer, frame.packetId());
            buffer.writeBytes(frame.payload().asReadOnlyBuffer());
            Object decoded = decode(protocol, buffer);
            if (buffer.isReadable()) {
                throw new IncompatibleAdapterException("the payload is longer than packet " + frame.packetId());
            }
            if (!(decoded instanceof Packet<?> packet)) {
                throw new IncompatibleAdapterException("packet " + frame.packetId() + " decoded to no packet");
            }
            return packet;
        } catch (IncompatibleAdapterException exception) {
            throw exception;
        } catch (RuntimeException | LinkageError exception) {
            throw new IncompatibleAdapterException(
                    "packet " + frame.packetId() + " cannot be decoded: " + exception.getMessage(), exception);
        } finally {
            buffer.release();
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static Object decode(ProtocolInfo<?> protocol, ByteBuf buffer) {
        return ((StreamCodec) protocol.codec()).decode(buffer);
    }
}
