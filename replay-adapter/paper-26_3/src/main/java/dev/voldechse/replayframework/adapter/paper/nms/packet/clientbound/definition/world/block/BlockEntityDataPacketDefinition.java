package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.world.block;

import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.RebuildingPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.capture.PacketDistribution;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.capture.SceneTrack;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.checkpoint.PacketCheckpointFamily;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.rewrite.ValueRewriteResult;
import java.util.Objects;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.entity.BlockEntityType;

/**
 * Complete read/rewrite/rebuild contract for {@code minecraft:block_entity_data}.
 *
 * <p>The tag schema depends entirely on the registered block-entity type and
 * is already sanitized by Paper before the packet reaches capture. Playback
 * therefore preserves a defensive copy instead of interpreting tag values as
 * identities or deriving a replacement from live world state.</p>
 */
final class BlockEntityDataPacketDefinition extends RebuildingPacketDefinition<
        NmsReplayPacketRewriter,
        ClientboundBlockEntityDataPacket,
        BlockEntityDataPacketDefinition.Value> {

    static final String IDENTIFIER = "minecraft:block_entity_data";

    BlockEntityDataPacketDefinition() {
        super(
                IDENTIFIER,
                PacketClassification.stateful(PacketDescriptor.PlaybackScope.SAFE),
                ClientboundBlockEntityDataPacket.class);
    }

    @Override
    public java.util.Optional<PacketCheckpointFamily> checkpointFamily() {
        return java.util.Optional.of(PacketCheckpointFamily.BLOCK_ENTITY);
    }

    @Override
    protected Value read(ClientboundBlockEntityDataPacket packet) {
        return new Value(packet.getPos(), packet.getType(), packet.getTag());
    }

    @Override
    protected ValueRewriteResult<Value> rewrite(
            Value value,
            NmsReplayPacketRewriter context) {
        // The tag schema is selected by the block-entity type. UUID-, integer-
        // or position-shaped entries are block content, not verified playback
        // identities, so the complete opaque value must remain unchanged.
        return ValueRewriteResult.send(value);
    }

    @Override
    protected ClientboundBlockEntityDataPacket rebuild(Value value) {
        return new ClientboundBlockEntityDataPacket(
                value.position(), value.type(), value.tag());
    }

    record Value(BlockPos position, BlockEntityType<?> type, CompoundTag tag) {

        Value {
            Objects.requireNonNull(position, "position");
            Objects.requireNonNull(type, "type");
            tag = Objects.requireNonNull(tag, "tag").copy();
        }

        @Override
        public CompoundTag tag() {
            return tag.copy();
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
