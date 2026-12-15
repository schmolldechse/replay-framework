package dev.voldechse.replayframework.adapter.paper.packet.clientbound.definition;

import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;

/**
 * Known PLAY transport data that is never captured.
 *
 * <p>The control classification makes it non-captured, non-replayable and
 * non-checkpoint data with an unsafe playback scope. The registry still lists
 * the packet type in diagnostics, but a recording receives no frame.
 * {@link ClientboundPacketDefinition} therefore rejects the descriptor before
 * invoking a codec or a rewrite hook.</p>
 *
 * @param <C> playback-session context type
 */
public abstract class AbstractBlockedPacketDefinition<C> extends ClientboundPacketDefinition<C> {

    protected AbstractBlockedPacketDefinition(int packetId, String identifier) {
        super(packetId, identifier, PacketClassification.control());
    }
}
