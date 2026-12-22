package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.entity.state;

import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.RebuildingPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.capture.PacketDistribution;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.checkpoint.PacketCheckpointFamily;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.rewrite.ValueRewriteResult;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundSetEntityLinkPacket;

/** Complete read/rewrite/rebuild contract for {@code minecraft:set_entity_link}. */
final class SetEntityLinkPacketDefinition extends RebuildingPacketDefinition<
        NmsReplayPacketRewriter,
        ClientboundSetEntityLinkPacket,
        SetEntityLinkPacketDefinition.Value> {

    static final String IDENTIFIER = "minecraft:set_entity_link";

    SetEntityLinkPacketDefinition() {
        super(
                IDENTIFIER,
                PacketClassification.stateful(
                        PacketDescriptor.PlaybackScope.REWRITE_IDENTITIES),
                ClientboundSetEntityLinkPacket.class);
    }

    @Override
    public java.util.Optional<PacketCheckpointFamily> checkpointFamily() {
        return java.util.Optional.of(PacketCheckpointFamily.PASSENGERS);
    }

    @Override
    protected Value read(ClientboundSetEntityLinkPacket packet) {
        return new Value(packet.getSourceId(), packet.getDestId());
    }

    @Override
    protected ValueRewriteResult<Value> rewrite(
            Value value,
            NmsReplayPacketRewriter context) {
        int destinationId = value.destinationId() == 0
                ? 0
                : context.mapEntityId(value.destinationId());
        return ValueRewriteResult.send(new Value(
                context.mapEntityId(value.sourceId()), destinationId));
    }

    @Override
    protected ClientboundSetEntityLinkPacket rebuild(Value value) {
        // Paper exposes only an Entity-based constructor. Decode the exact native
        // two-Int shape so a mapped pair can be rebuilt without looking up live entities.
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            buffer.writeInt(value.sourceId());
            buffer.writeInt(value.destinationId());
            return ClientboundSetEntityLinkPacket.STREAM_CODEC.decode(buffer);
        } finally {
            buffer.release();
        }
    }

    record Value(int sourceId, int destinationId) {
        // Destination ID zero is Paper's unlink sentinel; other values are entity IDs.
    }

    @Override
    public PacketDistribution distribution() {
        return PacketDistribution.BROADCAST;
    }
}
