package dev.voldechse.replayframework.adapter.paper.nms.playback;

import dev.voldechse.replayframework.adapter.codec.PacketCodec;
import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.packet.PacketRegistry;
import dev.voldechse.replayframework.adapter.paper.channel.PipelineNames;
import dev.voldechse.replayframework.adapter.paper.content.SceneModel;
import dev.voldechse.replayframework.adapter.paper.nms.capture.PaperConnectionAccessor;
import dev.voldechse.replayframework.adapter.paper.nms.content.NmsRecordedContent;
import dev.voldechse.replayframework.adapter.paper.nms.numbers.NmsPacketDecoder;
import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.nms.playback.viewer.NmsViewResetter;
import dev.voldechse.replayframework.adapter.paper.nms.playback.viewer.ReplayEntityInteractions;
import dev.voldechse.replayframework.adapter.paper.nms.version.AdapterVersion;
import dev.voldechse.replayframework.adapter.paper.playback.PlaybackHooks;
import dev.voldechse.replayframework.adapter.paper.playback.viewer.ViewResetter;
import dev.voldechse.replayframework.adapter.paper.playback.viewer.ViewerParts;
import dev.voldechse.replayframework.adapter.paper.playback.viewer.ViewerRewriter;
import dev.voldechse.replayframework.adapter.paper.playback.viewer.ViewerSimulation;
import dev.voldechse.replayframework.adapter.playback.PlaybackIdentityContext;
import dev.voldechse.replayframework.api.recording.BlockPosition;
import io.netty.channel.Channel;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundSetObjectivePacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket;
import net.minecraft.network.protocol.game.ClientboundSetSimulationDistancePacket;
import net.minecraft.network.protocol.game.ClientboundTickingStatePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.ServerScoreboard;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Scoreboard;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.craftbukkit.scoreboard.CraftScoreboard;
import org.bukkit.entity.Player;

/**
 * The Paper half of playback: the viewer connection's live codec, the
 * classification of live packets, and the rewriter, resetter, scene and
 * interaction handler of each viewer.
 */
public final class NmsPlaybackHooks implements PlaybackHooks {

    private static final String CLIENTBOUND_PREFIX = "play.clientbound.";

    private final PaperConnectionAccessor accessor;
    private final PacketRegistry registry;
    private final AdapterVersion version;
    private final NmsPacketDecoder decoder;
    private final NmsRecordedContent content;

    /**
     * @param accessor access to Paper connections
     * @param registry the verified packet registry
     * @param version what the version module brings
     * @param decoder decodes recorded packets
     * @param content makes the scenes the viewers are shown
     */
    public NmsPlaybackHooks(
            PaperConnectionAccessor accessor,
            PacketRegistry registry,
            AdapterVersion version,
            NmsPacketDecoder decoder,
            NmsRecordedContent content) {
        this.accessor = Objects.requireNonNull(accessor, "accessor");
        this.registry = Objects.requireNonNull(registry, "registry");
        this.version = Objects.requireNonNull(version, "version");
        this.decoder = Objects.requireNonNull(decoder, "decoder");
        this.content = Objects.requireNonNull(content, "content");
    }

    @Override
    public PacketRegistry registry() {
        return registry;
    }

    @Override
    public Channel channel(Player viewer) {
        PaperConnectionAccessor.ConnectionHandle connection = accessor.connectionFor(viewer);
        if (connection == null) {
            throw new IllegalStateException("playback viewer has no open connection");
        }
        return connection.channel();
    }

    @Override
    public ViewerParts open(Player viewer, Channel channel, ViewerParts.Callbacks callbacks) {
        Objects.requireNonNull(viewer, "viewer");
        Objects.requireNonNull(channel, "channel");
        Objects.requireNonNull(callbacks, "callbacks");
        PaperConnectionAccessor.ConnectionHandle connection =
                new PaperConnectionAccessor.ConnectionHandle(viewer.getUniqueId(), channel);
        PacketCodec<Object> codec = new NmsPacketCodec(accessor, connection, registry, decoder);
        return new Parts(
                viewer,
                codec,
                new NmsViewResetter(registry, callbacks::write,
                        () -> {
                            ServerPlayer player = ((CraftPlayer) viewer).getHandle();
                            return List.of(
                                    player.level().clockManager().createFullSyncPacket(player),
                                    ClientboundTickingStatePacket.from(MinecraftServer.getServer().tickRateManager()),
                                    new ClientboundSetSimulationDistancePacket(viewer.getSimulationDistance()));
                        },
                        version.minecraft()));
    }

    /** The descriptor of a live clientbound packet object, by its type; no encoding needed. */
    Optional<PacketDescriptor> classify(Object livePacket) {
        if (!(livePacket instanceof Packet<?> packet)
                || packet.type() == null
                || packet.type().flow() != PacketFlow.CLIENTBOUND) {
            return Optional.empty();
        }
        return registry.find(CLIENTBOUND_PREFIX + packet.type().id());
    }

    /** The parts of one viewer. */
    private final class Parts implements ViewerParts {
        private final PacketCodec<Object> codec;
        private final ViewResetter resetter;

        private final Player viewer;

        private Parts(Player viewer, PacketCodec<Object> codec, ViewResetter resetter) {
            this.viewer = viewer;
            this.codec = codec;
            this.resetter = resetter;
        }

        @Override
        public PacketCodec<Object> codec() {
            return codec;
        }

        @Override
        public Optional<PacketDescriptor> classify(Object livePacket) {
            return NmsPlaybackHooks.this.classify(livePacket);
        }

        @Override
        public ViewerRewriter rewriter(PlaybackIdentityContext context, int observerEntityId) {
            return new NmsReplayPacketRewriter(
                    version.packets(), context, Set.of(context.observerId()), Set.of(observerEntityId),
                    () -> ((CraftPlayer) viewer).getHandle().position());
        }

        @Override
        public void hideLiveScoreboard(Consumer<List<Object>> write) {
            MinecraftServer.getServer().execute(() -> {
                Scoreboard board = ((CraftScoreboard) viewer.getScoreboard()).getHandle();
                List<Object> packets = new ArrayList<>();
                board.getPlayerTeams().forEach(team ->
                        packets.add(ClientboundSetPlayerTeamPacket.createRemovePacket(team)));
                // A client only knows the objectives that are shown somewhere.
                Arrays.stream(DisplaySlot.values())
                        .map(board::getDisplayObjective)
                        .filter(Objects::nonNull)
                        .distinct()
                        .forEach(objective -> packets.add(new ClientboundSetObjectivePacket(objective, 1)));
                write.accept(packets);
            });
        }

        @Override
        public void restoreLiveScoreboard() {
            MinecraftServer.getServer().execute(() -> {
                if (viewer.isOnline()) {
                    MinecraftServer.getServer().getPlayerList().updateEntireScoreboard(
                            (ServerScoreboard) ((CraftScoreboard) viewer.getScoreboard()).getHandle(),
                            ((CraftPlayer) viewer).getHandle());
                }
            });
        }

        @Override
        public Object tickingState(ViewerSimulation.State state) {
            return new ClientboundTickingStatePacket(state.rate(), state.frozen());
        }

        @Override
        public ViewResetter resetter() {
            return resetter;
        }

        @Override
        public SceneModel newScene() {
            return content.newScene();
        }

        @Override
        public void installInteractions(Channel channel, Interactions interactions) {
            var pipeline = channel.pipeline();
            if (pipeline.get(ReplayEntityInteractions.HANDLER_NAME) != null
                    || pipeline.get(PipelineNames.PACKET_HANDLER) == null) {
                return;
            }
            pipeline.addBefore(
                    PipelineNames.PACKET_HANDLER,
                    ReplayEntityInteractions.HANDLER_NAME,
                    new ReplayEntityInteractions(
                            interactions::entity,
                            interactions::entityInteracted,
                            (pos, hand) -> interactions.block(new BlockPosition(pos.getX(), pos.getY(), pos.getZ()), hand),
                            interactions::blockInteracted,
                            interactions::fail,
                            version.minecraft()));
        }

        @Override
        public void uninstallInteractions(Channel channel) {
            if (channel.pipeline().get(ReplayEntityInteractions.HANDLER_NAME) != null) {
                channel.pipeline().remove(ReplayEntityInteractions.HANDLER_NAME);
            }
        }
    }
}
