package dev.voldechse.replayframework.adapter.paper.v26_3.packet.clientbound.definition.connection;

import dev.voldechse.replayframework.adapter.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.RebuildingPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.RecipientCopies;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ValueRewriteResult;
import dev.voldechse.replayframework.adapter.paper.v26_3.playback.Paper26_3ReplayPacketRewriter;
import net.minecraft.network.protocol.game.ClientboundTickingStepPacket;

/**
 * Complete read/rewrite/rebuild contract for {@code minecraft:ticking_step}.
 *
 * <p>It advances a client whose ticking stands. Only the playback writes it,
 * to pace the viewer's client below normal speed; the scene never records it,
 * because the server's own steps are not part of the scene. A step that
 * reached a replay anyway is dropped, since it would advance the viewer's
 * client on top of the playback's own steps.</p>
 */
final class Id131TickingStepPacketDefinition extends RebuildingPacketDefinition<
        Paper26_3ReplayPacketRewriter,
        ClientboundTickingStepPacket,
        Id131TickingStepPacketDefinition.Value> {

    static final int PACKET_ID = 0x83;
    static final String IDENTIFIER = "minecraft:ticking_step";

    Id131TickingStepPacketDefinition() {
        super(
                PACKET_ID,
                IDENTIFIER,
                PacketClassification.ephemeral(PacketDescriptor.PlaybackScope.SAFE),
                ClientboundTickingStepPacket.class);
    }

    @Override
    protected Value read(ClientboundTickingStepPacket packet) {
        return new Value(packet.tickSteps());
    }

    @Override
    protected ValueRewriteResult<Value> rewrite(Value value, Paper26_3ReplayPacketRewriter context) {
        return ValueRewriteResult.drop("the playback owns the viewer's stepping");
    }

    @Override
    protected ClientboundTickingStepPacket rebuild(Value value) {
        return new ClientboundTickingStepPacket(value.ticks());
    }

    record Value(int ticks) {
    }

    /** Never recorded: no scene value samples it. */
    @Override
    public RecipientCopies recipientCopies() {
        return RecipientCopies.deliveredByScene();
    }
}
