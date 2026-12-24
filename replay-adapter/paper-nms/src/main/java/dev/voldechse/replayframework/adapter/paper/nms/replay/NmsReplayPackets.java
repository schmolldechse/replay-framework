package dev.voldechse.replayframework.adapter.paper.nms.replay;

import dev.voldechse.replayframework.adapter.content.RecordedContent;
import dev.voldechse.replayframework.adapter.inspect.PacketInspector;
import dev.voldechse.replayframework.adapter.packet.PacketRegistry;
import dev.voldechse.replayframework.adapter.paper.nms.capture.PaperConnectionAccessor;
import dev.voldechse.replayframework.adapter.paper.nms.content.NmsRecordedContent;
import dev.voldechse.replayframework.adapter.paper.nms.inspect.NmsPacketInspector;
import dev.voldechse.replayframework.adapter.paper.nms.numbers.NmsPacketDecoder;
import dev.voldechse.replayframework.adapter.paper.nms.numbers.RecordedRegistries;
import dev.voldechse.replayframework.adapter.paper.nms.playback.NmsPlaybackHooks;
import dev.voldechse.replayframework.adapter.paper.nms.protocol.NmsPlayProtocol;
import dev.voldechse.replayframework.adapter.paper.nms.version.AdapterVersion;
import dev.voldechse.replayframework.adapter.paper.playback.PaperPlaybackBridge;
import dev.voldechse.replayframework.adapter.playback.PlaybackBridge;
import dev.voldechse.replayframework.adapter.playback.PlaybackIdentityContext;
import dev.voldechse.replayframework.adapter.replay.ReplayPackets;
import dev.voldechse.replayframework.api.replay.content.MissingEntry;
import dev.voldechse.replayframework.format.manifest.PayloadNumbers;
import java.util.Objects;
import java.util.function.Consumer;
import net.minecraft.core.RegistryAccess;
import org.bukkit.entity.Player;

/** The packets of one Paper replay. */
public final class NmsReplayPackets implements ReplayPackets {

    private final Server server;
    private final NmsPacketDecoder decoder;
    private final NmsRecordedContent content;
    private final PacketInspector inspector;

    /**
     * @param server what all replays share
     * @param numbers what the numbers in the packets mean
     * @param missing receives each entry the packets refer to and this server lacks, once
     */
    public NmsReplayPackets(Server server, PayloadNumbers numbers, Consumer<MissingEntry> missing) {
        this.server = Objects.requireNonNull(server, "server");
        RecordedRegistries recorded = RecordedRegistries.shown(server.registries(), numbers, missing);
        this.decoder = new NmsPacketDecoder(server.registries(), recorded, numbers);
        this.content = new NmsRecordedContent(
                server.packets(), decoder::decode, recorded, server.version().minecraft());
        this.inspector = new NmsPacketInspector(
                NmsPlayProtocol.clientbound(RecordedRegistries.named(server.registries(), numbers)));
    }

    /**
     * What the replays of a server share.
     *
     * @param version what the version module brings
     * @param registries the registries of the server
     * @param packets the verified packet registry
     * @param connections access to Paper connections
     * @param playbackFailures receives a failure of a playback until its session takes over
     */
    public record Server(
            AdapterVersion version,
            RegistryAccess registries,
            PacketRegistry packets,
            PaperConnectionAccessor connections,
            Consumer<Throwable> playbackFailures) {

        /** Validates that every part is present. */
        public Server {
            Objects.requireNonNull(version, "version");
            Objects.requireNonNull(registries, "registries");
            Objects.requireNonNull(packets, "packets");
            Objects.requireNonNull(connections, "connections");
            Objects.requireNonNull(playbackFailures, "playbackFailures");
        }
    }

    @Override
    public RecordedContent content() {
        return content;
    }

    @Override
    public PacketInspector inspector() {
        return inspector;
    }

    @Override
    public PlaybackBridge openPlayback(Player viewer, PlaybackIdentityContext identity) {
        PlaybackBridge bridge = new PaperPlaybackBridge(
                new NmsPlaybackHooks(server.connections(), server.packets(), server.version(), decoder, content),
                viewer,
                server.playbackFailures());
        bridge.setIdentityContext(identity);
        return bridge;
    }
}
