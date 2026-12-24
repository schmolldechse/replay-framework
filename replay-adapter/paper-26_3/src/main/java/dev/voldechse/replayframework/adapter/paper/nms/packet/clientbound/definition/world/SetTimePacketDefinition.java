package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.world;

import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.RebuildingPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.checkpoint.PacketCheckpointFamily;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.recipient.RecipientCopies;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.rewrite.ValueRewriteResult;
import java.util.Map;
import java.util.Objects;
import net.minecraft.core.Holder;
import net.minecraft.network.protocol.game.ClientboundSetTimePacket;
import net.minecraft.world.clock.ClockNetworkState;
import net.minecraft.world.clock.WorldClock;

/**
 * Complete read/rewrite/rebuild contract for {@code minecraft:set_time}.
 *
 * <p>Clock updates are deltas keyed by registry-backed world clocks: a packet can contain no
 * updates, one changed clock, or several clocks. Preserve that map as sent rather than inferring
 * state for clocks absent from a delta.</p>
 */
final class SetTimePacketDefinition extends RebuildingPacketDefinition<
        NmsReplayPacketRewriter,
        ClientboundSetTimePacket,
        SetTimePacketDefinition.Value> {

    static final String IDENTIFIER = "minecraft:set_time";

    SetTimePacketDefinition() {
        super(
                IDENTIFIER,
                PacketClassification.stateful(PacketDescriptor.PlaybackScope.SAFE),
                ClientboundSetTimePacket.class);
    }

    @Override
    public java.util.Optional<PacketCheckpointFamily> checkpointFamily() {
        return java.util.Optional.of(PacketCheckpointFamily.GLOBAL_STATE);
    }

    @Override
    protected Value read(ClientboundSetTimePacket packet) {
        return new Value(packet.gameTime(), packet.clockUpdates());
    }

    @Override
    protected ValueRewriteResult<Value> rewrite(
            Value value,
            NmsReplayPacketRewriter context) {
        // The clocks keep the recorded rate: the client counts them on with its own
        // ticking, which the playback owns, so they stand with a pause.
        return ValueRewriteResult.send(value);
    }

    @Override
    protected ClientboundSetTimePacket rebuild(Value value) {
        return new ClientboundSetTimePacket(value.gameTime(), value.clockUpdates());
    }

    record Value(long gameTime, Map<Holder<WorldClock>, ClockNetworkState> clockUpdates) {
        Value {
            clockUpdates = Map.copyOf(Objects.requireNonNull(clockUpdates, "clockUpdates"));
        }
    }

    /** Time is sampled by the scene. */
    @Override
    public RecipientCopies recipientCopies() {
        return RecipientCopies.deliveredByScene();
    }
}
