package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.effect.animation;

import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.RebuildingPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.capture.PacketDistribution;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.rewrite.ValueRewriteResult;
import net.minecraft.network.protocol.game.ClientboundTakeItemEntityPacket;

/** Complete read/rewrite/rebuild contract for {@code minecraft:take_item_entity}. */
final class TakeItemEntityPacketDefinition extends RebuildingPacketDefinition<
        NmsReplayPacketRewriter,
        ClientboundTakeItemEntityPacket,
        TakeItemEntityPacketDefinition.Value> {

    static final String IDENTIFIER = "minecraft:take_item_entity";

    TakeItemEntityPacketDefinition() {
        super(
                IDENTIFIER,
                PacketClassification.ephemeral(
                        PacketDescriptor.PlaybackScope.REWRITE_IDENTITIES),
                ClientboundTakeItemEntityPacket.class);
    }

    @Override
    protected Value read(ClientboundTakeItemEntityPacket packet) {
        return new Value(packet.getItemId(), packet.getPlayerId(), packet.getAmount());
    }

    @Override
    protected ValueRewriteResult<Value> rewrite(
            Value value,
            NmsReplayPacketRewriter context) {
        return ValueRewriteResult.send(new Value(
                context.mapEntityId(value.itemEntityId()),
                context.mapEntityId(value.collectorEntityId()),
                value.amount()));
    }

    @Override
    protected ClientboundTakeItemEntityPacket rebuild(Value value) {
        return new ClientboundTakeItemEntityPacket(
                value.itemEntityId(), value.collectorEntityId(), value.amount());
    }

    /** Both leading fields are entity references. Amount is the original pickup stack count. */
    record Value(int itemEntityId, int collectorEntityId, int amount) {}

    @Override
    public PacketDistribution distribution() {
        return PacketDistribution.BROADCAST;
    }
}
