package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.entity;

import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.RebuildingPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.capture.PacketDistribution;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.capture.SceneMembership;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.rewrite.ValueRewriteResult;
import java.util.List;
import java.util.Objects;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;

/** Complete read/rewrite/rebuild contract for {@code minecraft:remove_entities}. */
final class RemoveEntitiesPacketDefinition extends RebuildingPacketDefinition<
        NmsReplayPacketRewriter,
        ClientboundRemoveEntitiesPacket,
        RemoveEntitiesPacketDefinition.Value> {

    static final String IDENTIFIER = "minecraft:remove_entities";

    RemoveEntitiesPacketDefinition() {
        super(
                IDENTIFIER,
                PacketClassification.stateful(
                        PacketDescriptor.PlaybackScope.REWRITE_IDENTITIES).deltaOnly(),
                ClientboundRemoveEntitiesPacket.class);
    }

    @Override
    protected Value read(ClientboundRemoveEntitiesPacket packet) {
        return new Value(packet.getEntityIds().intStream().boxed().toList());
    }

    @Override
    protected ValueRewriteResult<Value> rewrite(
            Value value,
            NmsReplayPacketRewriter context) {
        List<Integer> rewrittenIds = value.entityIds().stream()
                .map(context::mapEntityId)
                .toList();
        value.entityIds().forEach(context::forgetEntityType);
        return ValueRewriteResult.send(new Value(rewrittenIds));
    }

    @Override
    protected ClientboundRemoveEntitiesPacket rebuild(Value value) {
        return new ClientboundRemoveEntitiesPacket(
                value.entityIds().stream().mapToInt(Integer::intValue).toArray());
    }

    /**
     * Every entry targets an entity to remove; the list has no absent-ID
     * sentinel, so even unusual signed values are passed through identity
     * mapping. Keep entry order and duplicates as recorded.
     */
    record Value(List<Integer> entityIds) {

        Value {
            Objects.requireNonNull(entityIds, "entityIds");
            entityIds = List.copyOf(entityIds);
        }
    }

    @Override
    public PacketDistribution distribution() {
        return PacketDistribution.VIEW_MEMBERSHIP;
    }

    @Override
    public SceneMembership sceneMembership(Object decodedPacket) {
        return SceneMembership.entitiesLost(
                ClientboundRemoveEntitiesPacket.class.cast(decodedPacket).getEntityIds().toIntArray());
    }
}
