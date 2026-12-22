package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.entity.movement;

import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.RebuildingPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.capture.PacketDistribution;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.rewrite.ValueRewriteResult;
import java.util.Objects;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.world.phys.Vec3;

/** Complete read/rewrite/rebuild contract for {@code minecraft:set_entity_motion}. */
final class SetEntityMotionPacketDefinition extends RebuildingPacketDefinition<
        NmsReplayPacketRewriter,
        ClientboundSetEntityMotionPacket,
        SetEntityMotionPacketDefinition.Value> {

    static final String IDENTIFIER = "minecraft:set_entity_motion";

    SetEntityMotionPacketDefinition() {
        super(
                IDENTIFIER,
                PacketClassification.stateful(
                        PacketDescriptor.PlaybackScope.REWRITE_IDENTITIES).deltaOnly(),
                ClientboundSetEntityMotionPacket.class);
    }

    @Override
    protected Value read(ClientboundSetEntityMotionPacket packet) {
        return new Value(packet.id(), packet.movement());
    }

    @Override
    protected ValueRewriteResult<Value> rewrite(
            Value value,
            NmsReplayPacketRewriter context) {
        return ValueRewriteResult.send(new Value(
                context.mapEntityId(value.entityId()), value.movement()));
    }

    @Override
    protected ClientboundSetEntityMotionPacket rebuild(Value value) {
        return new ClientboundSetEntityMotionPacket(value.entityId(), value.movement());
    }

    record Value(int entityId, Vec3 movement) {

        Value {
            Objects.requireNonNull(movement, "movement");
        }
    }

    @Override
    public PacketDistribution distribution() {
        return PacketDistribution.BROADCAST;
    }
}
