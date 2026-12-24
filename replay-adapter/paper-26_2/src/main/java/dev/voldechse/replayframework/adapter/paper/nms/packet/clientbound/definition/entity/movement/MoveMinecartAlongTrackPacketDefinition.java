package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.entity.movement;

import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.RebuildingPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.capture.PacketDistribution;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.rewrite.ValueRewriteResult;
import java.util.List;
import java.util.Objects;
import net.minecraft.network.protocol.game.ClientboundMoveMinecartPacket;
import net.minecraft.world.entity.vehicle.minecart.NewMinecartBehavior.MinecartStep;

/** Complete read/rewrite/rebuild contract for {@code minecraft:move_minecart_along_track}. */
final class MoveMinecartAlongTrackPacketDefinition extends RebuildingPacketDefinition<
        NmsReplayPacketRewriter,
        ClientboundMoveMinecartPacket,
        MoveMinecartAlongTrackPacketDefinition.Value> {

    static final String IDENTIFIER = "minecraft:move_minecart_along_track";

    MoveMinecartAlongTrackPacketDefinition() {
        super(
                IDENTIFIER,
                PacketClassification.stateful(
                        PacketDescriptor.PlaybackScope.REWRITE_IDENTITIES).deltaOnly(),
                ClientboundMoveMinecartPacket.class);
    }

    @Override
    protected Value read(ClientboundMoveMinecartPacket packet) {
        return new Value(packet.entityId(), packet.lerpSteps());
    }

    @Override
    protected ValueRewriteResult<Value> rewrite(
            Value value,
            NmsReplayPacketRewriter context) {
        return ValueRewriteResult.send(new Value(
                context.mapEntityId(value.entityId()), value.lerpSteps()));
    }

    @Override
    protected ClientboundMoveMinecartPacket rebuild(Value value) {
        return new ClientboundMoveMinecartPacket(value.entityId(), value.lerpSteps());
    }

    /**
     * The ordered steps describe an interpolated minecart trajectory, so keep
     * each native step intact instead of flattening this into one position.
     */
    record Value(int entityId, List<MinecartStep> lerpSteps) {

        Value {
            Objects.requireNonNull(lerpSteps, "lerpSteps");
            lerpSteps = List.copyOf(lerpSteps);
        }
    }

    @Override
    public PacketDistribution distribution() {
        return PacketDistribution.BROADCAST;
    }
}
