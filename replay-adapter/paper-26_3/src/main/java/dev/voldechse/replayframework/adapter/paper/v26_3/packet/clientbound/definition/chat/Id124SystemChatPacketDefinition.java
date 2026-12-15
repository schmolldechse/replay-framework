package dev.voldechse.replayframework.adapter.paper.v26_3.packet.clientbound.definition.chat;

import dev.voldechse.replayframework.adapter.CaptureChat;
import dev.voldechse.replayframework.adapter.CaptureContext;
import dev.voldechse.replayframework.adapter.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.CaptureAudience;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.CaptureContexts;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketCaptureState;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketDelivery;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketRewriteResult;
import dev.voldechse.replayframework.adapter.paper.v26_3.playback.Paper26_3ReplayPacketRewriter;
import dev.voldechse.replayframework.api.recording.ChatKind;
import java.util.Optional;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;

/**
 * Capture-policy contract for {@code minecraft:system_chat}.
 *
 * <p>Messages broadcast by the server use the chat policy: vanilla public
 * broadcasts such as death, join, quit and advancement messages are public,
 * while other messages need full recipient coverage. A message to one player
 * or an action-bar overlay is never public. The text stays eligible for
 * chat-policy filtering.</p>
 */
final class Id124SystemChatPacketDefinition
        extends ClientboundPacketDefinition<Paper26_3ReplayPacketRewriter> {

    static final int PACKET_ID = 0x7C;
    static final String IDENTIFIER = "minecraft:system_chat";

    Id124SystemChatPacketDefinition() {
        super(
                PACKET_ID,
                IDENTIFIER,
                PacketClassification.configurable(PacketDescriptor.PlaybackScope.SAFE));
    }

    @Override
    public CaptureContext captureContext(
            Object decodedPacket,
            PacketDescriptor descriptor,
            java.util.UUID connectionId,
            PacketCaptureState state,
            long serverTick) {
        CaptureContext base = super.captureContext(
                decodedPacket, descriptor, connectionId, state, serverTick);
        ClientboundSystemChatPacket packet = ClientboundSystemChatPacket.class.cast(decodedPacket);
        String text = packet.content().getString();
        return CaptureContexts.withChat(base, text, new CaptureChat(
                ChatKind.SYSTEM,
                Optional.empty(),
                Optional.empty(),
                "direct",
                packet.overlay(),
                VanillaChatRules.isPublicSystemMessage(packet.content(), packet.overlay())));
    }

    /** Chat is not a place: every recording of the world evaluates its coverage. */
    @Override
    public boolean worldWide() {
        return true;
    }

    @Override
    protected PacketRewriteResult rewriteSafe(
            Object decodedPacket,
            Paper26_3ReplayPacketRewriter context) {
        ClientboundSystemChatPacket packet = ClientboundSystemChatPacket.class.cast(decodedPacket);
        return !packet.overlay()
                ? PacketRewriteResult.send(decodedPacket)
                : PacketRewriteResult.drop("action bar does not belong to the scene");
    }

    /** A broadcast message has equal bytes for every recipient. */
    @Override
    public PacketDelivery packetDelivery() {
        return PacketDelivery.identicalPayload(CaptureAudience.CHAT);
    }
}
