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

/** Complete read/rewrite/rebuild contract for {@code minecraft:move_entity_pos}. */
final class MoveEntityPosPacketDefinition extends RebuildingPacketDefinition<
        NmsReplayPacketRewriter,
        ClientboundMoveEntityPacket.Pos,
        MoveEntityPosPacketDefinition.Value> {

    static final String IDENTIFIER = "minecraft:move_entity_pos";

    MoveEntityPosPacketDefinition() {
        super(
                IDENTIFIER,
                PacketClassification.stateful(
                        PacketDescriptor.PlaybackScope.REWRITE_IDENTITIES).deltaOnly(),
                ClientboundMoveEntityPacket.Pos.class);
    }

    @Override
    protected Value read(ClientboundMoveEntityPacket.Pos packet) {
        return new Value(
                readEntityId(packet),
                packet.getXa(),
                packet.getYa(),
                packet.getZa(),
                packet.isOnGround());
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
                value.onGround()));
    }

    @Override
    protected ClientboundMoveEntityPacket.Pos rebuild(Value value) {
        return new ClientboundMoveEntityPacket.Pos(
                value.entityId(),
                value.deltaX(),
                value.deltaY(),
                value.deltaZ(),
                value.onGround());
    }

    private static int readEntityId(ClientboundMoveEntityPacket.Pos packet) {
        // The NMS entity ID field is protected. Read it through the exact
        // version-native codec instead of using reflection or a parallel parser.
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            ClientboundMoveEntityPacket.Pos.STREAM_CODEC.encode(buffer, packet);
            return buffer.readVarInt();
        } finally {
            buffer.release();
        }
    }

    record Value(int entityId, short deltaX, short deltaY, short deltaZ, boolean onGround) {
        // Keep the signed fixed-point shorts verbatim: converting the 1/4096-block
        // deltas to floating point and back can change a movement update.
    }

    @Override
    public PacketDistribution distribution() {
        return PacketDistribution.BROADCAST;
    }
}
