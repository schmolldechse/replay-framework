package dev.voldechse.replayframework.adapter.paper.nms.content;

import dev.voldechse.replayframework.adapter.content.ObserverAnchor;
import dev.voldechse.replayframework.adapter.content.RecordedContent;
import dev.voldechse.replayframework.adapter.content.RecordedScene;
import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.packet.PacketRegistry;
import dev.voldechse.replayframework.adapter.paper.content.SceneModel;
import dev.voldechse.replayframework.adapter.paper.nms.state.NmsStateAspects;
import dev.voldechse.replayframework.adapter.paper.nms.version.MinecraftAccess;
import dev.voldechse.replayframework.api.recording.BlockPosition;
import dev.voldechse.replayframework.api.replay.content.RecordedSubject;
import dev.voldechse.replayframework.api.replay.content.SubjectState;
import dev.voldechse.replayframework.format.PacketPhase;
import dev.voldechse.replayframework.format.RawPacketFrame;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;

/**
 * Understands recorded Paper packets: scenes through the shared {@link
 * SceneModel} fed by {@link NmsSceneDecoder}, the state of subjects and the
 * contents of blocks.
 */
public final class NmsRecordedContent implements RecordedContent {

    private final PacketRegistry registry;
    private final Function<RawPacketFrame, Object> decoder;
    private final MinecraftAccess minecraft;

    /**
     * @param registry the verified packet registry
     * @param decoder decodes a frame into its native packet
     * @param minecraft what the version names or shapes differently
     */
    public NmsRecordedContent(
            PacketRegistry registry, Function<RawPacketFrame, Object> decoder, MinecraftAccess minecraft) {
        this.registry = Objects.requireNonNull(registry, "registry");
        this.decoder = Objects.requireNonNull(decoder, "decoder");
        this.minecraft = Objects.requireNonNull(minecraft, "minecraft");
    }

    /** A scene that knows nothing yet; the frames of one world are observed into it. */
    public SceneModel newScene() {
        return new SceneModel(new NmsSceneDecoder(decoder, minecraft));
    }

    @Override
    public RecordedScene scene(String world, List<RawPacketFrame> global, List<RawPacketFrame> frames) {
        SceneModel scene = newScene();
        observe(scene, world, global);
        observe(scene, world, frames);
        return new RecordedScene(scene.players(), scene.entities(world));
    }

    private void observe(SceneModel scene, String world, List<RawPacketFrame> frames) {
        for (RawPacketFrame frame : frames) {
            typeName(frame).ifPresent(typeName -> scene.observe(world, frame, typeName));
        }
    }

    @Override
    public Optional<SubjectState> subject(RecordedSubject subject, List<RawPacketFrame> frames) {
        return NmsStateAspects.ALL.decode(subject.kind(), frames.stream().map(decoder).toList());
    }

    @Override
    public Optional<SubjectState> block(BlockPosition position, List<RawPacketFrame> frames) {
        return NmsBlockStateDecoder.decode(
                position,
                frames,
                frame -> typeName(frame)
                        .map(typeName -> typeName.endsWith(":block_entity_data") || typeName.endsWith(":block_update"))
                        .orElse(false),
                decoder,
                MinecraftServer.getServer().registryAccess());
    }

    @Override
    public List<ObserverAnchor> observerAnchors(String world, List<RawPacketFrame> frames) {
        List<ObserverAnchor> anchors = new ArrayList<>();
        for (RawPacketFrame frame : frames) {
            if (!typeName(frame).map(typeName -> typeName.endsWith(":add_entity")).orElse(false)) {
                continue;
            }
            if (decoder.apply(frame) instanceof ClientboundAddEntityPacket packet) {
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
