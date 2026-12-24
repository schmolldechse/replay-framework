package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.entity.movement;

import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.RebuildingPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.capture.PacketDistribution;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.rewrite.ValueRewriteResult;
import io.netty.buffer.Unpooled;
import java.util.Objects;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.VecDelta;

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
            // Paper 26.3 wire: entity ID, packed ground flag and step count,
            // the delta, then the two rotation bytes. The protected entity ID
            // and rotation bytes are read from the native encoding.
            ClientboundMoveEntityPacket.PosRot.STREAM_CODEC.encode(buffer, packet);
            int entityId = buffer.readVarInt();
            int end = buffer.writerIndex();
            return new Value(
                    entityId,
                    packet.getPositionDelta(),
                    buffer.getByte(end - 2),
                    buffer.getByte(end - 1),
                    packet.isOnGround());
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
                value.delta(),
                value.yRot(),
                value.xRot(),
                value.onGround()));
    }

    @Override
    protected ClientboundMoveEntityPacket.PosRot rebuild(Value value) {
        return new ClientboundMoveEntityPacket.PosRot(
                value.entityId(),
                value.delta(),
                value.yRot(),
                value.xRot(),
                value.onGround());
    }

    record Value(
            int entityId,
            VecDelta delta,
            byte yRot,
            byte xRot,
            boolean onGround) {

        Value {
            Objects.requireNonNull(delta, "delta");
        }

        // Keep signed rotation bytes verbatim rather than unpacking them to
        // degrees and attempting a second, potentially different quantization.
    }

    @Override
    public PacketDistribution distribution() {
        return PacketDistribution.BROADCAST;
    }
}
