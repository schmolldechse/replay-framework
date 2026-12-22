package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.chat;

import dev.voldechse.replayframework.adapter.capture.CaptureContext;
import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.capture.CaptureContexts;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.capture.PacketCaptureState;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.capture.SceneTrack;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.recipient.RecipientCopies;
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
final class SystemChatPacketDefinition
        extends ClientboundPacketDefinition<NmsReplayPacketRewriter> {

    static final String IDENTIFIER = "minecraft:system_chat";

    SystemChatPacketDefinition() {
        super(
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
        return CaptureContexts.withChat(base, text);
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
