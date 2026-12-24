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
import net.minecraft.network.protocol.game.ClientboundSetBorderWarningDistancePacket;

/**
 * Complete read/rewrite/rebuild contract for {@code minecraft:set_border_warning_distance}.
 *
 * <p>The nonnegative warning distance in blocks is shared world-border state
 * and remains eligible for global-state checkpoints.</p>
 */
final class SetBorderWarningDistancePacketDefinition extends RebuildingPacketDefinition<
        NmsReplayPacketRewriter,
        ClientboundSetBorderWarningDistancePacket,
        SetBorderWarningDistancePacketDefinition.Value> {

    static final String IDENTIFIER = "minecraft:set_border_warning_distance";

    SetBorderWarningDistancePacketDefinition() {
        super(
                IDENTIFIER,
                PacketClassification.stateful(PacketDescriptor.PlaybackScope.SAFE).deltaOnly(),
                ClientboundSetBorderWarningDistancePacket.class);
    }

    @Override
    protected Value read(ClientboundSetBorderWarningDistancePacket packet) {
        return new Value(packet.getWarningBlocks());
    }

    @Override
    protected ValueRewriteResult<Value> rewrite(
            Value value,
            NmsReplayPacketRewriter context) {
        return ValueRewriteResult.send(value);
    }

    @Override
    protected ClientboundSetBorderWarningDistancePacket rebuild(Value value) {
        // Paper exposes only a WorldBorder constructor. Decode this packet's
        // exact VarInt field rather than sourcing unrelated live border state.
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            buffer.writeVarInt(value.warningBlocks());
            return ClientboundSetBorderWarningDistancePacket.STREAM_CODEC.decode(buffer);
        } finally {
            buffer.release();
        }
    }

    record Value(int warningBlocks) {

        Value {
            if (warningBlocks < 0) {
                throw new IncompatibleAdapterException(
                        "set_border_warning_distance must not be negative");
            }
        }
    }

    /** The border is sampled by the scene. */
    @Override
    public RecipientCopies recipientCopies() {
        return RecipientCopies.deliveredByScene();
    }
}
