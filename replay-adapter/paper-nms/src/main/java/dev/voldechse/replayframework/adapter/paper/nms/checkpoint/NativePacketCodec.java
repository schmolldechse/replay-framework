package dev.voldechse.replayframework.adapter.paper.nms.checkpoint;

import dev.voldechse.replayframework.adapter.IncompatibleAdapterException;
import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.packet.PacketDisposition;
import dev.voldechse.replayframework.adapter.paper.checkpoint.CheckpointCodec;
import dev.voldechse.replayframework.adapter.paper.checkpoint.EncodedPacket;
import dev.voldechse.replayframework.adapter.paper.checkpoint.PacketBlueprint;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinitionCatalog;
import dev.voldechse.replayframework.adapter.paper.protocol.PaperPacketRegistry;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.PacketPhase;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.Objects;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.ProtocolInfo;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.GameProtocols;
import net.minecraft.server.MinecraftServer;

/**
 * Paper clientbound codec independent of a player connection.
 *
 * <p>The bound protocol object is immutable after construction. Encoding is
 * serialized because the protocol codec and registry-backed buffer decorator
 * are version-owned objects whose thread-safety is not part of the Paper
 * contract.</p>
 */
public final class NativePacketCodec
        implements CheckpointCodec, AutoCloseable {

    private final PaperPacketRegistry registry;
    private final ClientboundPacketDefinitionCatalog<?> definitions;
    private final ProtocolInfo<?> protocolInfo;
    private final Object lock = new Object();
    private boolean closed;

    private NativePacketCodec(
            PaperPacketRegistry registry,
            ClientboundPacketDefinitionCatalog<?> definitions,
            ProtocolInfo<?> protocolInfo) {
        this.registry = Objects.requireNonNull(registry, "registry");
        this.definitions = Objects.requireNonNull(definitions, "definitions");
        this.protocolInfo = Objects.requireNonNull(protocolInfo, "protocolInfo");
        validateProtocol(protocolInfo);
    }

    /**
     * Binds the current server registry access to the Paper clientbound
     * protocol. This factory must be called on the Paper main thread.
     *
     * @param registry verified Paper packet registry
     * @param definitions the packets of the version
     * @return independent native packet codec
     */
    public static NativePacketCodec create(
            PaperPacketRegistry registry, ClientboundPacketDefinitionCatalog<?> definitions) {
        Objects.requireNonNull(registry, "registry");
        try {
            MinecraftServer server = MinecraftServer.getServer();
            if (server == null) {
                throw incompatible("Paper MinecraftServer is not initialized", null);
            }
            if (!server.isSameThread()) {
                throw incompatible("Paper native codec must be created on the server thread", null);
            }
            RegistryAccess registryAccess = Objects.requireNonNull(
                    server.registryAccess(),
                    "Paper server registry access");
            ProtocolInfo<?> protocolInfo = GameProtocols.CLIENTBOUND_TEMPLATE.bind(
                    RegistryFriendlyByteBuf.decorator(registryAccess));
            return new NativePacketCodec(registry, definitions, protocolInfo);
        } catch (IncompatibleAdapterException exception) {
            throw exception;
        } catch (RuntimeException | LinkageError exception) {
            throw incompatible("Paper clientbound protocol binding failed", exception);
        }
    }

    /** Creates a codec with an already-bound protocol for adapter-local tests. */
    public static NativePacketCodec forTesting(
            PaperPacketRegistry registry,
            ClientboundPacketDefinitionCatalog<?> definitions,
            ProtocolInfo<?> protocolInfo) {
        return new NativePacketCodec(registry, definitions, protocolInfo);
    }

    @Override
    public EncodedPacket encode(PacketBlueprint blueprint) {
        Objects.requireNonNull(blueprint, "blueprint");
        synchronized (lock) {
            ensureOpen();
            if (!(blueprint.nativePacket() instanceof Packet<?> packet)) {
                throw incompatible("checkpoint blueprint does not hold a Minecraft packet", null);
            }
            if (packet.type() == null || packet.type().flow() != PacketFlow.CLIENTBOUND) {
                throw incompatible("Paper checkpoint packet is not clientbound", null);
            }

            String packetTypeName = "play.clientbound." + packet.type().id();
            if (!packetTypeName.equals(blueprint.descriptorTypeName())) {
                throw incompatible("native checkpoint packet descriptor mismatch", null);
            }

            ByteBuf buffer = Unpooled.buffer();
            try {
                encodeNative(protocolInfo, buffer, packet);
                int packetId = readVarInt(buffer);
                PacketDescriptor descriptor = registry.find(
                                PacketPhase.PLAY,
                                PacketDescriptor.Direction.CLIENTBOUND,
                                packetId)
                        .orElseThrow(() -> incompatible(
                                "native checkpoint packet ID is not registered: " + packetId,
                                null));
                validateDescriptor(blueprint, packetTypeName, descriptor);

                byte[] payload = new byte[buffer.readableBytes()];
                buffer.readBytes(payload);
                return new EncodedPacket(
                        descriptor.typeName(),
                        PacketPhase.PLAY,
                        PacketDescriptor.Direction.CLIENTBOUND,
                        packetId,
                        blueprint.family(),
                        blueprint.worldKey(),
                        blueprint.targetKey(),
                        PacketPayload.owning(payload));
            } catch (IncompatibleAdapterException exception) {
                throw exception;
            } catch (RuntimeException | LinkageError exception) {
                throw incompatible("Paper native checkpoint encoding failed", exception);
            } finally {
                buffer.release();
            }
        }
    }

    /** Encodes a packet of a subject's or a block's state for a checkpoint. */
    @Override
    public StatePacket encodeStatePacket(Object nativePacket) {
        if (!(nativePacket instanceof Packet<?> packet)) {
            throw incompatible("checkpoint state is not a Minecraft packet", null);
        }
        EncodedStatePacket encoded = encodeState(packet);
        return new StatePacket(encoded.packetId(), encoded.payload());
    }

    /** Encodes one adapter-generated PLAY state packet for neutral capture. */
    public EncodedStatePacket encodeState(Packet<?> packet) {
        Objects.requireNonNull(packet, "packet");
        synchronized (lock) {
            ensureOpen();
            if (packet.type() == null || packet.type().flow() != PacketFlow.CLIENTBOUND) {
                throw incompatible("Paper synthetic state packet is not clientbound", null);
            }
            ByteBuf buffer = Unpooled.buffer();
            try {
                encodeNative(protocolInfo, buffer, packet);
                int packetId = readVarInt(buffer);
                PacketDescriptor descriptor = registry.find(
                                PacketPhase.PLAY,
                                PacketDescriptor.Direction.CLIENTBOUND,
                                packetId)
                        .orElseThrow(() -> incompatible(
                                "synthetic state packet ID is not registered: " + packetId,
                                null));
                // Sampled self-entity state is STATEFUL (position, head rotation,
                // equipment); the sampled arm swing is the EPHEMERAL animate packet.
                if (!descriptor.replayable()
                        || (descriptor.disposition() != PacketDisposition.STATEFUL
                                && descriptor.disposition() != PacketDisposition.EPHEMERAL)) {
                    throw incompatible(
                            "synthetic packet is not replayable entity state: "
                                    + descriptor.typeName(),
                            null);
                }
                byte[] payload = new byte[buffer.readableBytes()];
                buffer.readBytes(payload);
                return new EncodedStatePacket(packetId, PacketPayload.owning(payload), descriptor);
            } catch (IncompatibleAdapterException exception) {
                throw exception;
            } catch (RuntimeException | LinkageError exception) {
                throw incompatible("Paper synthetic state encoding failed", exception);
            } finally {
                buffer.release();
            }
        }
    }

    /**
     * Encodes a packet a virtual observer received.
     *
     * @return the wire data, or empty when the registry never captures this packet
     */
    public java.util.Optional<EncodedStatePacket> encodeObserved(Packet<?> packet) {
        Objects.requireNonNull(packet, "packet");
        synchronized (lock) {
            ensureOpen();
            if (packet.type() == null || packet.type().flow() != PacketFlow.CLIENTBOUND) {
                throw incompatible("Paper observed packet is not clientbound", null);
            }
            ByteBuf buffer = Unpooled.buffer();
            try {
                encodeNative(protocolInfo, buffer, packet);
                int packetId = readVarInt(buffer);
                PacketDescriptor descriptor = registry.find(
                                PacketPhase.PLAY,
                                PacketDescriptor.Direction.CLIENTBOUND,
                                packetId)
                        .orElseThrow(() -> incompatible(
                                "observed packet ID is not registered: " + packetId,
                                null));
                if (!registry.capturedFromTraffic(
                        PacketPhase.PLAY, PacketDescriptor.Direction.CLIENTBOUND, packetId)) {
                    return java.util.Optional.empty();
                }
                byte[] payload = new byte[buffer.readableBytes()];
                buffer.readBytes(payload);
                return java.util.Optional.of(new EncodedStatePacket(packetId, PacketPayload.owning(payload), descriptor));
            } catch (IncompatibleAdapterException exception) {
                throw exception;
            } catch (RuntimeException | LinkageError exception) {
                throw incompatible("Paper observed packet encoding failed", exception);
            } finally {
                buffer.release();
            }
        }
    }

    /**
     * Decodes a stored PLAY packet with the registries bound to this codec.
     *
     * @param packetId packet ID
     * @param payload payload without the packet ID
     * @return the native packet
     */
    public Packet<?> decode(int packetId, byte[] payload) {
        Objects.requireNonNull(payload, "payload");
        synchronized (lock) {
            ensureOpen();
            ByteBuf buffer = Unpooled.buffer();
            try {
                net.minecraft.network.VarInt.write(buffer, packetId);
                buffer.writeBytes(payload);
                Object decoded = decodeNative(protocolInfo, buffer);
                if (buffer.isReadable()) {
                    throw incompatible("the payload is longer than packet " + packetId, null);
                }
                if (!(decoded instanceof Packet<?> packet)) {
                    throw incompatible("packet " + packetId + " decoded to no packet", null);
                }
                return packet;
            } catch (IncompatibleAdapterException exception) {
                throw exception;
            } catch (RuntimeException | LinkageError exception) {
                throw incompatible("packet " + packetId + " cannot be decoded: " + exception.getMessage(), exception);
            } finally {
                buffer.release();
            }
        }
    }

    /** Immutable wire data produced for an adapter-generated state transition. */
    public record EncodedStatePacket(
            int packetId,
            PacketPayload payload,
            PacketDescriptor descriptor) {

        public EncodedStatePacket {
            if (packetId < 0) {
                throw new IllegalArgumentException("packetId must not be negative");
            }
            Objects.requireNonNull(payload, "payload");
            Objects.requireNonNull(descriptor, "descriptor");
        }
    }

    @Override
    public void close() {
        synchronized (lock) {
            closed = true;
        }
    }

    private static void validateProtocol(ProtocolInfo<?> protocolInfo) {
        if (protocolInfo.id() != net.minecraft.network.ConnectionProtocol.PLAY
                || protocolInfo.flow() != PacketFlow.CLIENTBOUND
                || protocolInfo.codec() == null) {
            throw incompatible("Paper checkpoint codec is not PLAY clientbound", null);
        }
    }

    private void validateDescriptor(
            PacketBlueprint blueprint,
            String packetTypeName,
            PacketDescriptor descriptor) {
        if (!packetTypeName.equals(descriptor.typeName())
                || !blueprint.descriptorTypeName().equals(descriptor.typeName())) {
            throw incompatible("native checkpoint packet ID descriptor mismatch", null);
        }
        if (descriptor.phase() != PacketPhase.PLAY
                || descriptor.direction() != PacketDescriptor.Direction.CLIENTBOUND
                || descriptor.disposition() == PacketDisposition.CONTROL
                || descriptor.disposition() == PacketDisposition.UNSUPPORTED
                || !descriptor.replayable()
                || !descriptor.checkpointRelevant()) {
            throw incompatible(
                    "native checkpoint packet is not replayable: " + descriptor.typeName(), null);
        }
        if (definitions.find(descriptor.typeName())
                .flatMap(ClientboundPacketDefinition::checkpointFamily)
                .orElse(null) != blueprint.family()) {
            throw incompatible("native checkpoint packet family mismatch", null);
        }
    }

    private void ensureOpen() {
        if (closed) {
            throw new IllegalStateException("Paper native checkpoint codec is closed");
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void encodeNative(
            ProtocolInfo<?> protocolInfo,
            ByteBuf buffer,
            Packet<?> packet) {
        ((StreamCodec) protocolInfo.codec()).encode(buffer, packet);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static Object decodeNative(ProtocolInfo<?> protocolInfo, ByteBuf buffer) {
        return ((StreamCodec) protocolInfo.codec()).decode(buffer);
    }

    private static int readVarInt(ByteBuf buffer) {
        int value = 0;
        int shift = 0;
        while (shift < 35) {
            if (!buffer.isReadable()) {
                throw incompatible("Paper checkpoint codec emitted no packet ID", null);
            }
            int current = buffer.readUnsignedByte();
            value |= (current & 0x7F) << shift;
            if ((current & 0x80) == 0) {
                return value;
            }
            shift += 7;
        }
        throw incompatible("Paper checkpoint packet ID exceeds VarInt bounds", null);
    }

    private static IncompatibleAdapterException incompatible(String message, Throwable cause) {
        return cause == null
                ? new IncompatibleAdapterException(message)
                : new IncompatibleAdapterException(message, cause);
    }
}
