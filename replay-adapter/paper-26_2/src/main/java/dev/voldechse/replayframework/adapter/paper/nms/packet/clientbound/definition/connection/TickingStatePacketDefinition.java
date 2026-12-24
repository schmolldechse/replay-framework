package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.connection;

import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.RebuildingPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.checkpoint.PacketCheckpointFamily;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.recipient.RecipientCopies;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.rewrite.ValueRewriteResult;
import dev.voldechse.replayframework.adapter.paper.playback.viewer.ViewerSimulation;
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
final class TickingStatePacketDefinition extends RebuildingPacketDefinition<
        NmsReplayPacketRewriter,
        ClientboundTickingStatePacket,
        TickingStatePacketDefinition.Value> {

    static final String IDENTIFIER = "minecraft:ticking_state";

    TickingStatePacketDefinition() {
        super(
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
    protected ValueRewriteResult<Value> rewrite(Value value, NmsReplayPacketRewriter context) {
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
