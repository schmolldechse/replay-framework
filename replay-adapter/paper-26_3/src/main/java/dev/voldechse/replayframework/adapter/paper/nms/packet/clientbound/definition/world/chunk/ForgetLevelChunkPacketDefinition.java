package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.world.chunk;

import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.RebuildingPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.capture.PacketDistribution;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.capture.SceneMembership;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.capture.SceneTrack;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.rewrite.ValueRewriteResult;
import java.util.Objects;
import net.minecraft.network.protocol.game.ClientboundForgetLevelChunkPacket;
import net.minecraft.world.level.ChunkPos;

/**
 * Complete read/rewrite/rebuild contract for {@code minecraft:forget_level_chunk}.
 *
 * <p>The packet unloads a chunk column from the receiving client's view. Paper
 * encodes its signed X/Z coordinates as one packed long. Preserve the native
 * {@link ChunkPos} exactly and send the recorded unload so stale terrain is
 * removed from the observer's scene; the packet contains no playback identity
 * and its position is also part of checkpointed chunk state.</p>
 */
final class ForgetLevelChunkPacketDefinition extends RebuildingPacketDefinition<
        NmsReplayPacketRewriter,
        ClientboundForgetLevelChunkPacket,
        ForgetLevelChunkPacketDefinition.Value> {

    static final String IDENTIFIER = "minecraft:forget_level_chunk";

    ForgetLevelChunkPacketDefinition() {
        super(
                IDENTIFIER,
                PacketClassification.stateful(PacketDescriptor.PlaybackScope.SAFE).deltaOnly(),
                ClientboundForgetLevelChunkPacket.class);
    }

    @Override
    protected Value read(ClientboundForgetLevelChunkPacket packet) {
        return new Value(packet.pos());
    }

    @Override
    protected ValueRewriteResult<Value> rewrite(
            Value value,
            NmsReplayPacketRewriter context) {
        // Do not consult the live world or chunk tracker. The recorded packet
        // is the state change that must be applied to the observer's world.
        return ValueRewriteResult.send(value);
    }

    @Override
    protected ClientboundForgetLevelChunkPacket rebuild(Value value) {
        return new ClientboundForgetLevelChunkPacket(value.position());
    }

    record Value(ChunkPos position) {

        Value {
            Objects.requireNonNull(position, "position");
        }
    }

    @Override
    public PacketDistribution distribution() {
        return PacketDistribution.VIEW_MEMBERSHIP;
    }

    @Override
    public SceneMembership sceneMembership(Object decodedPacket) {
        ClientboundForgetLevelChunkPacket packet = ClientboundForgetLevelChunkPacket.class.cast(decodedPacket);
        return SceneMembership.chunkLost(packet.pos().x(), packet.pos().z());
    }

    @Override
    public SceneTrack sceneTrack() {
        return SceneTrack.TERRAIN;
    }
}
