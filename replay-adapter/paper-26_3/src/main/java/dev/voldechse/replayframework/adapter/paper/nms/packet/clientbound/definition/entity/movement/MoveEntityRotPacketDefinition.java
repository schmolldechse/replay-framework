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

/** Complete read/rewrite/rebuild contract for {@code minecraft:move_entity_rot}. */
final class MoveEntityRotPacketDefinition extends RebuildingPacketDefinition<
        NmsReplayPacketRewriter,
        ClientboundMoveEntityPacket.Rot,
        MoveEntityRotPacketDefinition.Value> {

    static final String IDENTIFIER = "minecraft:move_entity_rot";

    MoveEntityRotPacketDefinition() {
        super(
                IDENTIFIER,
                PacketClassification.stateful(
                        PacketDescriptor.PlaybackScope.REWRITE_IDENTITIES).deltaOnly(),
                ClientboundMoveEntityPacket.Rot.class);
    }

    @Override
    protected Value read(ClientboundMoveEntityPacket.Rot packet) {
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            // Paper 26.3 wire: entity ID, ground flag, then the two rotation
            // bytes (26.2 wrote the ground flag last).
            ClientboundMoveEntityPacket.Rot.STREAM_CODEC.encode(buffer, packet);
            int entityId = buffer.readVarInt();
            boolean onGround = buffer.readBoolean();
            byte yRot = buffer.readByte();
            byte xRot = buffer.readByte();
            return new Value(entityId, yRot, xRot, onGround);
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
                value.yRot(),
                value.xRot(),
                value.onGround()));
    }

    @Override
    protected ClientboundMoveEntityPacket.Rot rebuild(Value value) {
        return new ClientboundMoveEntityPacket.Rot(
                value.entityId(), value.yRot(), value.xRot(), value.onGround());
    }

    record Value(int entityId, byte yRot, byte xRot, boolean onGround) {
        // Keep the quantized rotation bytes verbatim; converting them to
        // degrees and back can change the encoded angles.
    }

    @Override
    public PacketDistribution distribution() {
        return PacketDistribution.BROADCAST;
    }
}
