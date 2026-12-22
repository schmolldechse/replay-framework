package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.entity.movement;

import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.RebuildingPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.capture.PacketDistribution;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.checkpoint.PacketCheckpointFamily;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.rewrite.ValueRewriteResult;
import net.minecraft.network.protocol.game.ClientboundProjectilePowerPacket;

/**
 * Complete read/rewrite/rebuild contract for {@code minecraft:projectile_power}.
 *
 * <p>The acceleration value is independent from the adjacent projectile motion update. Keep its
 * recorded double intact while rewriting the projectile entity ID for the playback session.</p>
 */
final class ProjectilePowerPacketDefinition extends RebuildingPacketDefinition<
        NmsReplayPacketRewriter,
        ClientboundProjectilePowerPacket,
        ProjectilePowerPacketDefinition.Value> {

    static final String IDENTIFIER = "minecraft:projectile_power";

    ProjectilePowerPacketDefinition() {
        super(
                IDENTIFIER,
                PacketClassification.stateful(PacketDescriptor.PlaybackScope.REWRITE_IDENTITIES),
                ClientboundProjectilePowerPacket.class);
    }

    @Override
    public java.util.Optional<PacketCheckpointFamily> checkpointFamily() {
        return java.util.Optional.of(PacketCheckpointFamily.ENTITY_METADATA);
    }

    @Override
    protected Value read(ClientboundProjectilePowerPacket packet) {
        return new Value(packet.getId(), packet.getAccelerationPower());
    }

    @Override
    protected ValueRewriteResult<Value> rewrite(
            Value value,
            NmsReplayPacketRewriter context) {
        return ValueRewriteResult.send(new Value(
                context.mapEntityId(value.entityId()), value.accelerationPower()));
    }

    @Override
    protected ClientboundProjectilePowerPacket rebuild(Value value) {
        return new ClientboundProjectilePowerPacket(value.entityId(), value.accelerationPower());
    }

    record Value(int entityId, double accelerationPower) {}

    @Override
    public PacketDistribution distribution() {
        return PacketDistribution.BROADCAST;
    }
}
