package dev.voldechse.replayframework.adapter.paper.v26_3.packet.clientbound.definition.ui;

import dev.voldechse.replayframework.adapter.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.CaptureAudience;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketDelivery;
import dev.voldechse.replayframework.adapter.paper.v26_3.playback.Paper26_3ReplayPacketRewriter;

/**
 * Announcement contract for {@code minecraft:set_subtitle_text}.
 *
 * <p>The component is the receiving client's pending subtitle for a title
 * sequence. It is recorded only when the recording opts into public
 * announcements and every online player received it; then it is replayed
 * unchanged.</p>
 */
final class Id114SetSubtitleTextPacketDefinition
        extends ClientboundPacketDefinition<Paper26_3ReplayPacketRewriter> {

    static final int PACKET_ID = 0x72;
    static final String IDENTIFIER = "minecraft:set_subtitle_text";

    Id114SetSubtitleTextPacketDefinition() {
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
