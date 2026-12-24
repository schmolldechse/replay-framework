package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.connection;

import dev.voldechse.replayframework.adapter.capture.CaptureContext;
import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.capture.PacketCaptureState;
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
final class LoginPacketDefinition
        extends ClientboundPacketDefinition<NmsReplayPacketRewriter> {

    static final String IDENTIFIER = "minecraft:login";

    LoginPacketDefinition() {
        super(IDENTIFIER, PacketClassification.control());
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
        return super.captureContext(decodedPacket, descriptor, connectionId, state, serverTick);
    }

}
