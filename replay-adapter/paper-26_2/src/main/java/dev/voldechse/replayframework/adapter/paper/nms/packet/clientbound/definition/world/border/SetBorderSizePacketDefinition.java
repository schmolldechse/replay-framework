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
import net.minecraft.network.protocol.game.ClientboundSetBorderSizePacket;

/**
 * Complete read/rewrite/rebuild contract for {@code minecraft:set_border_size}.
 *
 * <p>The packet snaps the shared world border to one diameter immediately. Its
 * single value has no playback identity and remains eligible for global-state
 * checkpoints.</p>
 */
final class SetBorderSizePacketDefinition extends RebuildingPacketDefinition<
        NmsReplayPacketRewriter,
        ClientboundSetBorderSizePacket,
        SetBorderSizePacketDefinition.Value> {

    static final String IDENTIFIER = "minecraft:set_border_size";

    SetBorderSizePacketDefinition() {
        super(
                IDENTIFIER,
                PacketClassification.stateful(PacketDescriptor.PlaybackScope.SAFE).deltaOnly(),
                ClientboundSetBorderSizePacket.class);
    }

    @Override
    protected Value read(ClientboundSetBorderSizePacket packet) {
        return new Value(packet.getSize());
    }

    @Override
    protected ValueRewriteResult<Value> rewrite(
            Value value,
            NmsReplayPacketRewriter context) {
        return ValueRewriteResult.send(value);
    }

    @Override
    protected ClientboundSetBorderSizePacket rebuild(Value value) {
        // Paper exposes only a WorldBorder constructor. Decode the exact
        // one-double packet shape instead of sourcing unrelated border state.
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            buffer.writeDouble(value.size());
            return ClientboundSetBorderSizePacket.STREAM_CODEC.decode(buffer);
        } finally {
            buffer.release();
        }
    }

    record Value(double size) {

        Value {
            if (!Double.isFinite(size) || size < 0.0) {
                throw new IncompatibleAdapterException(
                        "set_border_size size must be finite and non-negative");
            }
        }
    }

    /** The border is sampled by the scene. */
    @Override
    public RecipientCopies recipientCopies() {
        return RecipientCopies.deliveredByScene();
    }
}
