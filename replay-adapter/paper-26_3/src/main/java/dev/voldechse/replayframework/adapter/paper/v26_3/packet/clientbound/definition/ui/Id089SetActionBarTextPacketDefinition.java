package dev.voldechse.replayframework.adapter.paper.v26_3.packet.clientbound.definition.ui;

import dev.voldechse.replayframework.adapter.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.CaptureAudience;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketDelivery;
import dev.voldechse.replayframework.adapter.paper.v26_3.playback.Paper26_3ReplayPacketRewriter;

/**
 * Announcement contract for {@code minecraft:set_action_bar_text}.
 *
 * <p>The transient action-bar message is recorded only when the recording
 * opts into public announcements and every online player received it; then it
 * is replayed unchanged. Otherwise it is not captured.</p>
 */
final class Id089SetActionBarTextPacketDefinition
        extends ClientboundPacketDefinition<Paper26_3ReplayPacketRewriter> {

    static final int PACKET_ID = 0x59;
    static final String IDENTIFIER = "minecraft:set_action_bar_text";

    Id089SetActionBarTextPacketDefinition() {
        super(
                PACKET_ID,
                IDENTIFIER,
                PacketClassification.configurable(PacketDescriptor.PlaybackScope.SAFE));
    }

    @Override
    public PacketDelivery packetDelivery() {
        return PacketDelivery.identicalPayload(CaptureAudience.ANNOUNCEMENT);
    }

    @Override
    public boolean worldWide() {
        return true;
    }
}
