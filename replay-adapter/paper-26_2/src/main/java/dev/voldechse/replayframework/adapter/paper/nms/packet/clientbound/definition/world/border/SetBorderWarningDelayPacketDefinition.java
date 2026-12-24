package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.world.border;

import dev.voldechse.replayframework.adapter.IncompatibleAdapterException;
import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.RebuildingPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.recipient.RecipientCopies;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.rewrite.ValueRewriteResult;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundSetBorderWarningDelayPacket;

/**
 * Complete read/rewrite/rebuild contract for {@code minecraft:set_border_warning_delay}.
 *
 * <p>The nonnegative delay is shared world-border state, stored as ticks by
 * Paper and eligible for global-state checkpoints.</p>
 */
final class SetBorderWarningDelayPacketDefinition extends RebuildingPacketDefinition<
        NmsReplayPacketRewriter,
        ClientboundSetBorderWarningDelayPacket,
        SetBorderWarningDelayPacketDefinition.Value> {

    static final String IDENTIFIER = "minecraft:set_border_warning_delay";

    SetBorderWarningDelayPacketDefinition() {
        super(
                IDENTIFIER,
                PacketClassification.stateful(PacketDescriptor.PlaybackScope.SAFE).deltaOnly(),
                ClientboundSetBorderWarningDelayPacket.class);
    }

    @Override
    protected Value read(ClientboundSetBorderWarningDelayPacket packet) {
        return new Value(packet.getWarningDelay());
    }

    @Override
    protected ValueRewriteResult<Value> rewrite(
            Value value,
            NmsReplayPacketRewriter context) {
        return ValueRewriteResult.send(value);
    }

    @Override
    protected ClientboundSetBorderWarningDelayPacket rebuild(Value value) {
        // Paper exposes only a WorldBorder constructor. Decode this packet's
        // exact VarInt field rather than sourcing unrelated live border state.
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            buffer.writeVarInt(value.warningDelay());
            return ClientboundSetBorderWarningDelayPacket.STREAM_CODEC.decode(buffer);
        } finally {
            buffer.release();
        }
    }

    record Value(int warningDelay) {

        Value {
            if (warningDelay < 0) {
                throw new IncompatibleAdapterException(
                        "set_border_warning_delay must not be negative");
            }
        }
    }

    /** The border is sampled by the scene. */
    @Override
    public RecipientCopies recipientCopies() {
        return RecipientCopies.deliveredByScene();
    }
}
