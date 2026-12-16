package dev.voldechse.replayframework.adapter.paper.v26_3.packet.clientbound.definition.entity;

import dev.voldechse.replayframework.adapter.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.RebuildingPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ValueRewriteResult;
import dev.voldechse.replayframework.adapter.paper.v26_3.playback.Paper26_3ReplayPacketRewriter;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import java.util.Objects;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.VecDelta;

/** Complete read/rewrite/rebuild contract for {@code minecraft:move_entity_pos}. */
final class Id054MoveEntityPosPacketDefinition extends RebuildingPacketDefinition<
        Paper26_3ReplayPacketRewriter,
        ClientboundMoveEntityPacket.Pos,
        Id054MoveEntityPosPacketDefinition.Value> {

    static final int PACKET_ID = 0x36;
    static final String IDENTIFIER = "minecraft:move_entity_pos";

    Id054MoveEntityPosPacketDefinition() {
        super(
                PACKET_ID,
                IDENTIFIER,
                PacketClassification.stateful(
                        PacketDescriptor.PlaybackScope.REWRITE_IDENTITIES).deltaOnly(),
                ClientboundMoveEntityPacket.Pos.class);
    }

    @Override
    protected Value read(ClientboundMoveEntityPacket.Pos packet) {
        return new Value(
                readEntityId(packet),
                packet.getPositionDelta(),
                packet.isOnGround());
    }

    @Override
    protected ValueRewriteResult<Value> rewrite(
            Value value,
            Paper26_3ReplayPacketRewriter context) {
        return ValueRewriteResult.send(new Value(
                context.mapEntityId(value.entityId()),
                value.delta(),
                value.onGround()));
    }

    @Override
    protected ClientboundMoveEntityPacket.Pos rebuild(Value value) {
        return new ClientboundMoveEntityPacket.Pos(
                value.entityId(),
                value.delta(),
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

    record Value(int entityId, VecDelta delta, boolean onGround) {
        // Paper 26.3 carries a linear or a stepped delta in 1/4096-block units.
        // The immutable native delta is kept as recorded; converting it to
        // floating point and back can change a movement update.
        Value {
            Objects.requireNonNull(delta, "delta");
        }
    }

    @Override
    public dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketDistribution distribution() {
        return dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketDistribution.BROADCAST;
    }
}
