package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.world.block;

import dev.voldechse.replayframework.adapter.IncompatibleAdapterException;
import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.RebuildingPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.capture.PacketDistribution;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.capture.SceneTrack;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.rewrite.ValueRewriteResult;
import java.util.Objects;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Complete read/rewrite/rebuild contract for {@code minecraft:block_update}.
 *
 * <p>The state is a canonical entry in the global block-state palette, not
 * merely a block type. It carries every property combination relevant to the
 * client, including orientation, shape, level, age and boolean properties.
 * Playback therefore preserves the registered state object exactly instead
 * of reconstructing it from a block name or the current server world.</p>
 */
final class BlockUpdatePacketDefinition extends RebuildingPacketDefinition<
        NmsReplayPacketRewriter,
        ClientboundBlockUpdatePacket,
        BlockUpdatePacketDefinition.Value> {

    static final String IDENTIFIER = "minecraft:block_update";

    BlockUpdatePacketDefinition() {
        super(
                IDENTIFIER,
                PacketClassification.stateful(PacketDescriptor.PlaybackScope.SAFE).deltaOnly(),
                ClientboundBlockUpdatePacket.class);
    }

    @Override
    protected Value read(ClientboundBlockUpdatePacket packet) {
        return new Value(packet.getPos(), packet.getBlockState());
    }

    @Override
    protected ValueRewriteResult<Value> rewrite(
            Value value,
            NmsReplayPacketRewriter context) {
        // A block state contains no playback identity. Resolving it from the
        // live world would replace recorded state with unrelated current data.
        return ValueRewriteResult.send(value);
    }

    @Override
    protected ClientboundBlockUpdatePacket rebuild(Value value) {
        return new ClientboundBlockUpdatePacket(value.position(), value.blockState());
    }

    record Value(BlockPos position, BlockState blockState) {

        Value {
            Objects.requireNonNull(position, "position");
            Objects.requireNonNull(blockState, "blockState");
            if (Block.BLOCK_STATE_REGISTRY.getId(blockState) < 0) {
                throw new IncompatibleAdapterException(
                        "block_update state is not in the global block-state palette");
            }
        }
    }

    @Override
    public PacketDistribution distribution() {
        return PacketDistribution.BROADCAST;
    }

    @Override
    public SceneTrack sceneTrack() {
        return SceneTrack.TERRAIN;
    }
}
