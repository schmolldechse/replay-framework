package dev.voldechse.replayframework.adapter.paper.v26_2.packet.clientbound.definition.connection;

import dev.voldechse.replayframework.adapter.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketCheckpointFamily;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.RebuildingPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.RecipientCopies;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ValueRewriteResult;
import dev.voldechse.replayframework.adapter.paper.playback.viewer.ViewerSimulation;
import dev.voldechse.replayframework.adapter.paper.v26_2.playback.Paper26_2ReplayPacketRewriter;
import java.util.Optional;
import net.minecraft.network.protocol.game.ClientboundTickingStatePacket;

/**
 * Complete read/rewrite/rebuild contract for {@code minecraft:ticking_state}.
 *
 * <p>The recording keeps whether the server's ticking was frozen. A replay
 * never applies the recorded rate or freeze to the viewer's client directly:
 * the playback owns the client's ticking, because the client's own movement
 * and the replay's pause and speed depend on it. The recorded freeze is one
 * input of {@link ViewerSimulation}, and the packet that reaches the client is
 * what the simulation decides.</p>
 */
final class Id127TickingStatePacketDefinition extends RebuildingPacketDefinition<
        Paper26_2ReplayPacketRewriter,
        ClientboundTickingStatePacket,
        Id127TickingStatePacketDefinition.Value> {

    static final int PACKET_ID = 0x7F;
    static final String IDENTIFIER = "minecraft:ticking_state";

    Id127TickingStatePacketDefinition() {
        super(
                PACKET_ID,
                IDENTIFIER,
                PacketClassification.stateful(PacketDescriptor.PlaybackScope.SAFE),
                ClientboundTickingStatePacket.class);
    }

    @Override
    public Optional<PacketCheckpointFamily> checkpointFamily() {
        return Optional.of(PacketCheckpointFamily.GLOBAL_STATE);
    }

    @Override
    protected Value read(ClientboundTickingStatePacket packet) {
        return new Value(packet.tickRate(), packet.isFrozen());
    }

    @Override
    protected ValueRewriteResult<Value> rewrite(Value value, Paper26_2ReplayPacketRewriter context) {
        ViewerSimulation simulation = context.simulation();
        simulation.recorded(value.frozen());
        ViewerSimulation.State state = simulation.state();
        return ValueRewriteResult.send(new Value(state.rate(), state.frozen()));
    }

    @Override
    protected ClientboundTickingStatePacket rebuild(Value value) {
        return new ClientboundTickingStatePacket(value.rate(), value.frozen());
    }

    record Value(float rate, boolean frozen) {
    }

    /** The ticking is sampled by the scene. */
    @Override
    public RecipientCopies recipientCopies() {
        return RecipientCopies.deliveredByScene();
    }
}
