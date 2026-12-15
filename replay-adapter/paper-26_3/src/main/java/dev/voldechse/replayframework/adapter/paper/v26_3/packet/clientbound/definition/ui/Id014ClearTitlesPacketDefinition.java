package dev.voldechse.replayframework.adapter.paper.v26_3.packet.clientbound.definition.ui;

import dev.voldechse.replayframework.adapter.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.CaptureAudience;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketDelivery;
import dev.voldechse.replayframework.adapter.paper.v26_3.playback.Paper26_3ReplayPacketRewriter;

/**
 * Announcement contract for {@code minecraft:clear_titles}.
 *
 * <p>The packet clears the receiving client's title and subtitle, optionally
 * resetting the fade timings; the action bar is a separate protocol feature.
 * It is recorded only when the recording opts into public announcements and
 * every online player received it; then it is replayed unchanged.</p>
 */
final class Id014ClearTitlesPacketDefinition
        extends ClientboundPacketDefinition<Paper26_3ReplayPacketRewriter> {

    static final int PACKET_ID = 0x0E;
    static final String IDENTIFIER = "minecraft:clear_titles";

    Id014ClearTitlesPacketDefinition() {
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
