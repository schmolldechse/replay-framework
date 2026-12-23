package dev.voldechse.replayframework.adapter.paper.nms.numbers;

import dev.voldechse.replayframework.adapter.IncompatibleAdapterException;
import dev.voldechse.replayframework.adapter.codec.MissingEntryException;
import dev.voldechse.replayframework.adapter.paper.nms.protocol.NmsPlayProtocol;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.manifest.PayloadNumbers;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.Objects;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.ProtocolInfo;
import net.minecraft.network.VarInt;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.Packet;

/**
 * Decodes the packets of one replay into packets of this server: whatever a
 * packet refers to is the entry of this server with the recorded name, and
 * what this server lacks is taken out.
 *
 * <p>It is thread-safe without a lock. The bound protocol is immutable, and
 * its packet codecs are the constants all player connections of the server
 * use at the same time.</p>
 */
public final class NmsPacketDecoder {

    private final RegistryAccess server;
    private final PayloadNumbers numbers;
    private final RecordedRegistries recorded;
    private final ProtocolInfo<?> protocol;
    private final RawNumbers raw;
    private final MissingEntryFilter filter;

    /**
     * @param server the registries of this server
     * @param recorded the same registries under the numbers of the replay
     * @param numbers the numbers of the replay
     */
    public NmsPacketDecoder(RegistryAccess server, RecordedRegistries recorded, PayloadNumbers numbers) {
        this.server = Objects.requireNonNull(server, "server");
        this.numbers = Objects.requireNonNull(numbers, "numbers");
        this.recorded = Objects.requireNonNull(recorded, "recorded");
        this.protocol = NmsPlayProtocol.clientbound(recorded);
        this.raw = new RawNumbers(recorded, server, numbers);
        this.filter = new MissingEntryFilter(server);
    }

    /**
     * Decodes one frame.
     *
     * @param frame a recorded PLAY clientbound packet
     * @return the native packet
     * @throws MissingEntryException when nothing is left of the packet without what this server lacks
     * @throws IncompatibleAdapterException when the payload is not such a packet
     */
    public Packet<?> decode(RawPacketFrame frame) {
        RawPacketFrame translated = raw.translate(frame);
        recorded.takeNameOnly();
        Packet<?> packet;
        try {
            packet = read(protocol, translated);
        } catch (IncompatibleAdapterException failure) {
            packet = withKnownItems(translated, failure);
        }
        return recorded.takeNameOnly()
                ? filter.apply(packet).orElseThrow(() -> new MissingEntryException(
                        "packet " + frame.packetId() + " is about something this server lacks", null))
                : packet;
    }

    /** The only packets that name entries, and so fail to decode without them, are messages. */
    private Packet<?> withKnownItems(RawPacketFrame frame, IncompatibleAdapterException failure) {
        if (recorded.complete()) {
            throw failure;
        }
        try {
            return HoverItems.known(frame, numbers, server)
                    .map(message -> read(protocol, message))
                    .orElseThrow(() -> failure);
        } catch (IncompatibleAdapterException still) {
            throw new MissingEntryException("packet " + frame.packetId() + " names something this server lacks", still);
        }
    }

    /**
     * Decodes one frame with a protocol.
     *
     * @throws IncompatibleAdapterException when the payload is not a packet of it
     */
    public static Packet<?> read(ProtocolInfo<?> protocol, RawPacketFrame frame) {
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
