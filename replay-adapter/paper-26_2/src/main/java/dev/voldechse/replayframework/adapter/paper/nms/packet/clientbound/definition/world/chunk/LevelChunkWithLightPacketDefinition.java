package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.world.chunk;

import dev.voldechse.replayframework.adapter.IncompatibleAdapterException;
import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.capture.PacketDistribution;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.capture.SceneMembership;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.capture.SceneTrack;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.checkpoint.PacketCheckpointFamily;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.rewrite.PacketRewriteResult;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;

/**
 * Complete chunk terrain, block entity, heightmap and light state for
 * {@code minecraft:level_chunk_with_light}.
 *
 * <p>Paper's native codec owns the version-specific section palettes, NBT and
 * light masks. The biomes have the numbers of this server since the packet was
 * decoded, and playback rewrites nothing else, so the native packet stays as
 * it is rather than being rebuilt from partial public accessors.</p>
 */
final class LevelChunkWithLightPacketDefinition
        extends ClientboundPacketDefinition<NmsReplayPacketRewriter> {

    static final String IDENTIFIER = "minecraft:level_chunk_with_light";

    LevelChunkWithLightPacketDefinition() {
        super(
                IDENTIFIER,
                PacketClassification.stateful(PacketDescriptor.PlaybackScope.SAFE));
    }

    @Override
    public java.util.Optional<PacketCheckpointFamily> checkpointFamily() {
        return java.util.Optional.of(PacketCheckpointFamily.CHUNK_LIGHT);
    }

    @Override
    protected PacketRewriteResult rewriteSafe(
            Object decodedPacket,
            NmsReplayPacketRewriter context) {
        if (!(decodedPacket instanceof ClientboundLevelChunkWithLightPacket packet)) {
            throw new IncompatibleAdapterException(
                    "decoded type for " + typeName() + " was "
                            + decodedPacket.getClass().getName()
                            + ", expected " + ClientboundLevelChunkWithLightPacket.class.getName());
        }
        return PacketRewriteResult.send(packet);
    }

    @Override
    public PacketDistribution distribution() {
        return PacketDistribution.VIEW_MEMBERSHIP;
    }

    @Override
    public SceneMembership sceneMembership(Object decodedPacket) {
        ClientboundLevelChunkWithLightPacket packet = ClientboundLevelChunkWithLightPacket.class.cast(decodedPacket);
        return SceneMembership.chunkGained(packet.getX(), packet.getZ());
    }

    @Override
    public SceneTrack sceneTrack() {
        return SceneTrack.TERRAIN;
    }
}
