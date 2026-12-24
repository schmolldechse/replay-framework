package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.entity.movement;

import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.RebuildingPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.capture.PacketDistribution;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.rewrite.ValueRewriteResult;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundRotateHeadPacket;

/** Complete read/rewrite/rebuild contract for {@code minecraft:rotate_head}. */
final class RotateHeadPacketDefinition extends RebuildingPacketDefinition<
        NmsReplayPacketRewriter,
        ClientboundRotateHeadPacket,
        RotateHeadPacketDefinition.Value> {

    static final String IDENTIFIER = "minecraft:rotate_head";

    RotateHeadPacketDefinition() {
        super(
                IDENTIFIER,
                PacketClassification.stateful(
                        PacketDescriptor.PlaybackScope.REWRITE_IDENTITIES).deltaOnly(),
                ClientboundRotateHeadPacket.class);
    }

    @Override
    protected Value read(ClientboundRotateHeadPacket packet) {
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            ClientboundRotateHeadPacket.STREAM_CODEC.encode(buffer, packet);
            return new Value(buffer.readVarInt(), buffer.readByte());
        } finally {
            buffer.release();
        }
    }

    @Override
    protected ValueRewriteResult<Value> rewrite(
            Value value,
            NmsReplayPacketRewriter context) {
        return ValueRewriteResult.send(new Value(
                context.mapEntityId(value.entityId()), value.headYaw()));
    }

    @Override
    protected ClientboundRotateHeadPacket rebuild(Value value) {
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            buffer.writeVarInt(value.entityId());
            buffer.writeByte(value.headYaw());
            // The native packet only exposes an Entity-based constructor. Its stream codec owns
            // the private wire constructor and lets playback rebuild it for a mapped entity ID.
            return ClientboundRotateHeadPacket.STREAM_CODEC.decode(buffer);
        } finally {
            buffer.release();
        }
    }

    record Value(int entityId, byte headYaw) {
        // Keep the quantized angle byte verbatim. Converting it to degrees and back is lossy.
    }

    @Override
    public PacketDistribution distribution() {
        return PacketDistribution.BROADCAST;
    }
}
