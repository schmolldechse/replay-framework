package dev.voldechse.replayframework.adapter.paper.v26_3.packet.clientbound.definition.ui;

import dev.voldechse.replayframework.adapter.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.CaptureAudience;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketDelivery;
import dev.voldechse.replayframework.adapter.paper.v26_3.playback.Paper26_3ReplayPacketRewriter;

/**
 * Announcement contract for {@code minecraft:set_title_text}.
 *
 * <p>The text becomes the receiving client's current title and is presented
 * according to the separately delivered title animation timings. It is
 * recorded only when the recording opts into public announcements and every
 * online player received it; then it is replayed unchanged.</p>
 */
final class Id116SetTitleTextPacketDefinition
        extends ClientboundPacketDefinition<Paper26_3ReplayPacketRewriter> {

    static final int PACKET_ID = 0x74;
    static final String IDENTIFIER = "minecraft:set_title_text";

    Id116SetTitleTextPacketDefinition() {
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
