package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.entity.movement;

import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.RebuildingPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.capture.PacketDistribution;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.rewrite.ValueRewriteResult;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;

/** Complete read/rewrite/rebuild contract for {@code minecraft:move_entity_pos_rot}. */
final class MoveEntityPosRotPacketDefinition extends RebuildingPacketDefinition<
        NmsReplayPacketRewriter,
        ClientboundMoveEntityPacket.PosRot,
        MoveEntityPosRotPacketDefinition.Value> {

    static final String IDENTIFIER = "minecraft:move_entity_pos_rot";

    MoveEntityPosRotPacketDefinition() {
        super(
                IDENTIFIER,
                PacketClassification.stateful(
                        PacketDescriptor.PlaybackScope.REWRITE_IDENTITIES).deltaOnly(),
                ClientboundMoveEntityPacket.PosRot.class);
    }

    @Override
    protected Value read(ClientboundMoveEntityPacket.PosRot packet) {
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            ClientboundMoveEntityPacket.PosRot.STREAM_CODEC.encode(buffer, packet);
            return new Value(
                    buffer.readVarInt(),
                    buffer.readShort(),
                    buffer.readShort(),
                    buffer.readShort(),
                    buffer.readByte(),
                    buffer.readByte(),
                    buffer.readBoolean());
        } finally {
            buffer.release();
        }
    }

    @Override
    protected ValueRewriteResult<Value> rewrite(
            Value value,
            NmsReplayPacketRewriter context) {
        return ValueRewriteResult.send(new Value(
                context.mapEntityId(value.entityId()),
                value.deltaX(),
                value.deltaY(),
                value.deltaZ(),
                value.yRot(),
                value.xRot(),
                value.onGround()));
    }

    @Override
    protected ClientboundMoveEntityPacket.PosRot rebuild(Value value) {
        return new ClientboundMoveEntityPacket.PosRot(
                value.entityId(),
                value.deltaX(),
                value.deltaY(),
                value.deltaZ(),
                value.yRot(),
                value.xRot(),
                value.onGround());
    }

    record Value(
            int entityId,
            short deltaX,
            short deltaY,
            short deltaZ,
            byte yRot,
            byte xRot,
            boolean onGround) {
        // Keep signed rotation bytes verbatim rather than unpacking them to
        // degrees and attempting a second, potentially different quantization.
    }

    @Override
    public PacketDistribution distribution() {
        return PacketDistribution.BROADCAST;
    }
}
