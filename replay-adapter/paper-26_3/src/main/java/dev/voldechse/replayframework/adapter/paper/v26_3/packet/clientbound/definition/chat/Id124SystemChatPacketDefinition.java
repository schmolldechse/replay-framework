package dev.voldechse.replayframework.adapter.paper.v26_3.packet.clientbound.definition.chat;

import dev.voldechse.replayframework.adapter.PacketDescriptor;
import dev.voldechse.replayframework.adapter.capture.CaptureContext;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketCaptureState;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.RecipientCopies;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.SceneTrack;
import dev.voldechse.replayframework.adapter.paper.v26_3.playback.Paper26_3ReplayPacketRewriter;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;

/**
 * Capture-policy contract for {@code minecraft:system_chat}.
 *
 * <p>The protocol does not say who may read a system message. It is recorded
 * and replayed as chat only when every online player received it, such as a
 * death, join, quit or advancement message or a broadcast of a plugin. Command
 * feedback, a message a plugin sends to one player or to a group, and the
 * action bar of one player (an overlay) never become scene data. The text of a
 * recorded message stays eligible for chat-policy filtering.</p>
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
        String text = ClientboundSystemChatPacket.class.cast(decodedPacket)
                .content().getString();
        return dev.voldechse.replayframework.adapter.paper.packet.clientbound.CaptureContexts
                .withChat(base, text);
    }

    /** An overlay is the action bar of one player, not chat. */
    @Override
    public boolean suppressesRecipientState(
            Object decodedPacket,
            PacketCaptureState state,
            long serverTick,
            String recipientWorld) {
        return ClientboundSystemChatPacket.class.cast(decodedPacket).overlay();
    }

    /** Chat is not a place: every recording of the world accepts it. */
    @Override
    public SceneTrack sceneTrack() {
        return SceneTrack.GLOBAL;
    }

    /** A broadcast message has equal bytes for every recipient. */
    @Override
    public RecipientCopies recipientCopies() {
        return RecipientCopies.deliveredToAllPlayers();
    }
}
