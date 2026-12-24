package dev.voldechse.replayframework.adapter.paper.nms.capture;

import dev.voldechse.replayframework.adapter.IncompatibleAdapterException;
import dev.voldechse.replayframework.adapter.codec.PacketCodec;
import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.packet.PacketRegistry;
import dev.voldechse.replayframework.adapter.paper.argus.platform.ArgusPlatform;
import dev.voldechse.replayframework.adapter.paper.argus.value.BossBarRegistry;
import dev.voldechse.replayframework.adapter.paper.capture.CaptureHooks;
import dev.voldechse.replayframework.adapter.paper.capture.ServerReport;
import dev.voldechse.replayframework.adapter.paper.channel.PipelineNames;
import dev.voldechse.replayframework.adapter.paper.nms.argus.NmsArgusPlatform;
import dev.voldechse.replayframework.adapter.paper.nms.checkpoint.NativePacketCodec;
import dev.voldechse.replayframework.adapter.paper.nms.version.AdapterVersion;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinitionCatalog;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.PacketPhase;
import dev.voldechse.replayframework.hook.event.ServerEvent;
import io.netty.channel.Channel;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import net.kyori.adventure.key.Key;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.bukkit.entity.Player;

/**
 * The Paper half of capture: the live codec and definitions, the Argus
 * platform, the identity of a connection, Paper's hook for new connections,
 * the serverbound definitions and the actor effects.
 */
public final class NmsCaptureHooks implements CaptureHooks {

    private static final Key CONNECTION_LISTENER_KEY = Key.key("replayframework", "capture_handlers");

    private final PaperConnectionAccessor accessor;
    private final PacketRegistry registry;
    private final NativePacketCodec codec;
    private final AdapterVersion version;
    private final NmsServerReports reports;

    /**
     * @param accessor access to Paper connections
     * @param registry the verified packet registry
     * @param codec encodes packets built on the server thread
     * @param version what the version module brings
     */
    public NmsCaptureHooks(
            PaperConnectionAccessor accessor,
            PacketRegistry registry,
            NativePacketCodec codec,
            AdapterVersion version) {
        this.accessor = Objects.requireNonNull(accessor, "accessor");
        this.registry = Objects.requireNonNull(registry, "registry");
        this.codec = Objects.requireNonNull(codec, "codec");
        this.version = Objects.requireNonNull(version, "version");
        this.reports = new NmsServerReports(version.minecraft());
    }

    @Override
    public PacketRegistry registry() {
        return registry;
    }

    @Override
    public ClientboundPacketDefinitionCatalog<?> definitions() {
        return version.packets();
    }

    @Override
    public ArgusPlatform argus(BossBarRegistry bossBars) {
        return new NmsArgusPlatform(bossBars, version.packets());
    }

    @Override
    public long serverTick() {
        return accessor.currentServerTick();
    }

    @Override
    public Channel channel(Player player) {
        return accessor.connectionFor(player).channel();
    }

    @Override
    public Optional<ConnectionPlayer> player(Channel channel) {
        if (channel.pipeline().get(PipelineNames.PACKET_HANDLER) instanceof Connection connection
                && connection.getPacketListener() instanceof ServerGamePacketListenerImpl game) {
            return Optional.of(new ConnectionPlayer(game.player.getUUID(), game.player.getGameProfile().name()));
        }
        return Optional.empty();
    }

    @Override
    public List<Object> unbundle(Object message) {
        return NmsArgusPlatform.unbundlePacket(message);
    }

    @Override
    public Optional<PacketCodec.EncodedPacket> encodeSent(Channel channel, Object message) {
        if (!(message instanceof Packet<?>)) {
            return Optional.empty();
        }
        Optional<ConnectionPlayer> player = player(channel);
        if (player.isEmpty()) {
            return Optional.empty();
        }
        PacketCodec.EncodedPacket wire = accessor.inspectAndEncode(
                new PaperConnectionAccessor.ConnectionHandle(player.get().id(), channel), message, registry);
        return wire.phase() == PacketPhase.PLAY
                ? Optional.of(wire)
                : Optional.empty();
    }

    @Override
    public Optional<PacketCodec.EncodedPacket> encodeObserved(Object packet) {
        return codec.encodeObserved(nativePacket(packet))
                .map(encoded -> clientbound(encoded.packetId(), encoded.payload()));
    }

    @Override
    public PacketCodec.EncodedPacket encodeState(Object packet) {
        NativePacketCodec.EncodedStatePacket encoded = codec.encodeState(nativePacket(packet));
        return clientbound(encoded.packetId(), encoded.payload());
    }

    @Override
    public List<ServerReport> reports(ServerEvent event) {
        return reports.of(event);
    }

    @Override
    public void watchConnections(Consumer<Channel> action) {
        Objects.requireNonNull(action, "action");
        io.papermc.paper.network.ChannelInitializeListenerHolder.addListener(CONNECTION_LISTENER_KEY, action::accept);
    }

    @Override
    public void stopWatchingConnections() {
        io.papermc.paper.network.ChannelInitializeListenerHolder.removeListener(CONNECTION_LISTENER_KEY);
    }

    private static Packet<?> nativePacket(Object packet) {
        if (!(packet instanceof Packet<?> nativePacket)) {
            throw new IncompatibleAdapterException("capture packet is not a Paper packet");
        }
        return nativePacket;
    }

    private static PacketCodec.EncodedPacket clientbound(int packetId, PacketPayload payload) {
        return new PacketCodec.EncodedPacket(
                PacketPhase.PLAY, PacketDescriptor.Direction.CLIENTBOUND, packetId, payload);
    }
}
