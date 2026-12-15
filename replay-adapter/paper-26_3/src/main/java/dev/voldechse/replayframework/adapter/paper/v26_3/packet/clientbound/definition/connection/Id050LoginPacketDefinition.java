package dev.voldechse.replayframework.adapter.paper.v26_3.packet.clientbound.definition.connection;

import dev.voldechse.replayframework.adapter.paper.packet.clientbound.definition.AbstractBlockedPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.v26_3.playback.Paper26_3ReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.CaptureContext;
import dev.voldechse.replayframework.adapter.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketCaptureState;
import java.util.UUID;
import net.kyori.adventure.key.Key;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;

/**
 * Discarded connection/world initialization packet for {@code minecraft:login}.
 *
 * <p>The PLAY login packet assigns the local player entity and installs the
 * available dimensions and common spawn information. Sending a recorded login
 * into an established playback connection would replace the observer's active
 * player/world context, so the frame is not recorded. Its context is still read
 * on the live server thread to update the connection's world and entity ID for
 * the packets that follow.</p>
 */
final class Id050LoginPacketDefinition
        extends AbstractBlockedPacketDefinition<Paper26_3ReplayPacketRewriter> {

    static final int PACKET_ID = 0x32;
    static final String IDENTIFIER = "minecraft:login";

    Id050LoginPacketDefinition() {
        super(PACKET_ID, IDENTIFIER);
    }

    @Override
    public CaptureContext captureContext(
            Object decodedPacket,
            PacketDescriptor descriptor,
            UUID connectionId,
            PacketCaptureState state,
            long serverTick) {
        ClientboundLoginPacket packet = ClientboundLoginPacket.class.cast(decodedPacket);
        Key world = Key.key(packet.commonPlayerSpawnInfo().dimension().identifier().toString());
        state.world(connectionId, world.toString());
        state.connectionEntityId(connectionId, packet.playerId());
        return super.captureContext(decodedPacket, descriptor, connectionId, state, serverTick);
    }

}
