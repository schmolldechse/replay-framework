package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.world.chunk;

import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.RebuildingPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.capture.PacketDistribution;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.checkpoint.PacketCheckpointFamily;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.rewrite.ValueRewriteResult;
import net.minecraft.network.protocol.game.ClientboundSetSimulationDistancePacket;

/**
 * Complete read/rewrite/rebuild contract for {@code minecraft:set_simulation_distance}.
 *
 * <p>The server-wide simulation distance is shared replay state. Preserve the native VarInt
 * unchanged so the client uses the value that was active in the recording.</p>
 */
final class SetSimulationDistancePacketDefinition extends RebuildingPacketDefinition<
        NmsReplayPacketRewriter,
        ClientboundSetSimulationDistancePacket,
        SetSimulationDistancePacketDefinition.Value> {

    static final String IDENTIFIER = "minecraft:set_simulation_distance";

    SetSimulationDistancePacketDefinition() {
        super(
                IDENTIFIER,
                PacketClassification.stateful(PacketDescriptor.PlaybackScope.SAFE),
                ClientboundSetSimulationDistancePacket.class);
    }

    @Override
    public java.util.Optional<PacketCheckpointFamily> checkpointFamily() {
        return java.util.Optional.of(PacketCheckpointFamily.GLOBAL_STATE);
    }

    @Override
    protected Value read(ClientboundSetSimulationDistancePacket packet) {
        return new Value(packet.simulationDistance());
    }

    @Override
    protected ValueRewriteResult<Value> rewrite(
            Value value,
            NmsReplayPacketRewriter context) {
        return ValueRewriteResult.send(value);
    }

    @Override
    protected ClientboundSetSimulationDistancePacket rebuild(Value value) {
        return new ClientboundSetSimulationDistancePacket(value.simulationDistance());
    }

    record Value(int simulationDistance) {}

    @Override
    public PacketDistribution distribution() {
        return PacketDistribution.VIEW_LOCAL;
    }
}
