package dev.voldechse.replayframework.adapter.paper.v26_3.packet.clientbound.definition.ui;

import dev.voldechse.replayframework.adapter.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.CaptureAudience;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketDelivery;
import dev.voldechse.replayframework.adapter.paper.v26_3.playback.Paper26_3ReplayPacketRewriter;

/**
 * Announcement contract for {@code minecraft:set_titles_animation}.
 *
 * <p>The fade-in, stay and fade-out durations are the receiving client's
 * active title timing configuration until changed or reset. It is recorded
 * only when the recording opts into public announcements and every online
 * player received it; then it is replayed unchanged.</p>
 */
final class Id117SetTitlesAnimationPacketDefinition
        extends ClientboundPacketDefinition<Paper26_3ReplayPacketRewriter> {

    static final int PACKET_ID = 0x75;
    static final String IDENTIFIER = "minecraft:set_titles_animation";

    Id117SetTitlesAnimationPacketDefinition() {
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
