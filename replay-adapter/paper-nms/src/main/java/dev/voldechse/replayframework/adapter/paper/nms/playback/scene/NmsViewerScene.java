package dev.voldechse.replayframework.adapter.paper.nms.playback.scene;

import dev.voldechse.replayframework.adapter.codec.PacketCodec;
import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.packet.PacketRegistry;
import dev.voldechse.replayframework.adapter.paper.nms.state.NmsStateAspects;
import dev.voldechse.replayframework.adapter.paper.nms.version.MinecraftAccess;
import dev.voldechse.replayframework.adapter.paper.playback.scene.SceneModel;
import dev.voldechse.replayframework.adapter.paper.playback.viewer.ViewerScene;
import dev.voldechse.replayframework.adapter.playback.scene.ObserverAnchor;
import dev.voldechse.replayframework.api.playback.RecordedPlayer;
import dev.voldechse.replayframework.api.playback.RecordedSubject;
import dev.voldechse.replayframework.api.playback.SubjectState;
import dev.voldechse.replayframework.api.recording.BlockPosition;
import dev.voldechse.replayframework.format.PacketPhase;
import dev.voldechse.replayframework.format.RawPacketFrame;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;

/**
 * What a Paper viewer's playback knows about the scene: the shared
 * {@link SceneModel} fed by {@link NmsSceneDecoder}, and the decoding of
 * subject and block state.
 */
public final class NmsViewerScene implements ViewerScene {

    private final PacketRegistry registry;
    private final PacketCodec<Object> codec;
    private final MinecraftAccess minecraft;

    public NmsViewerScene(PacketRegistry registry, PacketCodec<Object> codec, MinecraftAccess minecraft) {
        this.minecraft = Objects.requireNonNull(minecraft, "minecraft");
        this.registry = Objects.requireNonNull(registry, "registry");
        this.codec = Objects.requireNonNull(codec, "codec");
    }

    @Override
    public SceneModel newModel() {
        return new SceneModel(new NmsSceneDecoder(codec::decode, minecraft));
    }

    /** Reads the players of frames that are not played, with a scene of their own. */
    @Override
    public List<RecordedPlayer> players(String world, List<RawPacketFrame> frames) {
        SceneModel own = newModel();
        for (RawPacketFrame frame : frames) {
            typeName(frame).ifPresent(typeName -> own.observe(world, frame, typeName));
        }
        return own.players();
    }

    @Override
    public Optional<SubjectState> decodeState(RecordedSubject subject, List<RawPacketFrame> frames) {
        List<Object> packets = new ArrayList<>(frames.size());
        for (RawPacketFrame frame : frames) {
            packets.add(codec.decode(frame));
        }
        return NmsStateAspects.ALL.decode(subject.kind(), packets);
    }

    @Override
    public Optional<SubjectState> decodeBlock(BlockPosition position, List<RawPacketFrame> frames) {
        return NmsBlockStateDecoder.decode(
                position,
                frames,
                frame -> typeName(frame)
                        .map(typeName -> typeName.endsWith(":block_entity_data") || typeName.endsWith(":block_update"))
                        .orElse(false),
                codec::decode,
                net.minecraft.server.MinecraftServer.getServer().registryAccess());
    }

    @Override
    public List<ObserverAnchor> observerAnchors(String world, List<RawPacketFrame> frames) {
        return observerAnchors(world, frames, registry, codec);
    }

    /**
     * The players and living entities that frames spawn, players first: where a
     * viewer can be placed so that it sees the scene.
     */
    public static List<ObserverAnchor> observerAnchors(
            String world, List<RawPacketFrame> frames, PacketRegistry registry, PacketCodec<Object> codec) {
        Objects.requireNonNull(registry, "registry");
        Objects.requireNonNull(codec, "codec");
        List<ObserverAnchor> anchors = new ArrayList<>();
        for (RawPacketFrame frame : frames) {
            PacketDescriptor descriptor = registry.find(
                            PacketPhase.PLAY, PacketDescriptor.Direction.CLIENTBOUND, frame.packetId())
                    .orElse(null);
            if (descriptor == null || !descriptor.typeName().endsWith(":add_entity")) {
                continue;
            }
            if (codec.decode(frame) instanceof ClientboundAddEntityPacket packet) {
                EntityType<?> entityType = packet.getType();
                boolean player = "player".equals(EntityType.getKey(entityType).getPath());
                if (!player && entityType.getCategory() == MobCategory.MISC) {
                    continue;
                }
                anchors.add(new ObserverAnchor(
                        player ? ObserverAnchor.Kind.PLAYER : ObserverAnchor.Kind.ENTITY,
                        world,
                        packet.getX(), packet.getY(), packet.getZ(),
                        packet.getYRot(), packet.getXRot()));
            }
        }
        anchors.sort(Comparator.comparing(ObserverAnchor::kind));
        return List.copyOf(anchors);
    }

    private Optional<String> typeName(RawPacketFrame frame) {
        return registry.find(PacketPhase.PLAY, PacketDescriptor.Direction.CLIENTBOUND, frame.packetId())
                .map(PacketDescriptor::typeName);
    }
}
