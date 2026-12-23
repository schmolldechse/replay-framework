package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.world;

import dev.voldechse.replayframework.adapter.IncompatibleAdapterException;
import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.RebuildingPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.recipient.RecipientCopies;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.rewrite.ValueRewriteResult;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundLevelEventPacket;

/**
 * Complete read/rewrite/rebuild contract for {@code minecraft:level_event}.
 *
 * <p>Event IDs select one-shot sounds, particles, animations, and related
 * world effects. The {@code data} integer is intentionally retained as an
 * opaque signed value: its meaning depends on the event ID and can be a
 * registry ID, block-state ID, direction, color, count, or other parameter.
 * No common interpretation is safe here. The song of a jukebox has the number
 * of this server since the packet was decoded. The global flag is also preserved
 * because it controls whether sound volume is distance-relative.</p>
 */
final class LevelEventPacketDefinition extends RebuildingPacketDefinition<
        NmsReplayPacketRewriter,
        ClientboundLevelEventPacket,
        LevelEventPacketDefinition.Value> {

    static final String IDENTIFIER = "minecraft:level_event";

    LevelEventPacketDefinition() {
        super(
                IDENTIFIER,
                PacketClassification.ephemeral(PacketDescriptor.PlaybackScope.SAFE),
                ClientboundLevelEventPacket.class);
    }

    @Override
    protected Value read(ClientboundLevelEventPacket packet) {
        return new Value(
                packet.getType(),
                packet.getPos(),
                packet.getData(),
                packet.isGlobalEvent());
    }

    @Override
    protected ValueRewriteResult<Value> rewrite(
            Value value,
            NmsReplayPacketRewriter context) {
        return ValueRewriteResult.send(value);
    }

    @Override
    protected ClientboundLevelEventPacket rebuild(Value value) {
        return new ClientboundLevelEventPacket(
                value.eventId(), value.position(), value.data(), value.global());
    }

    record Value(int eventId, BlockPos position, int data, boolean global) {

        Value {
            if (position == null) {
                throw new IncompatibleAdapterException(
                        "level_event position must not be null");
            }
            position = position.immutable();
        }
    }

    /**
     * The hook is the source of every event. A global one is sent to each player
     * on its own, at a place moved towards that player; the hook reports it
     * where it happened.
     */
    @Override
    public RecipientCopies recipientCopies() {
        return RecipientCopies.sentByServer();
    }
}
