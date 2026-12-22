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
import net.minecraft.network.protocol.game.ClientboundDisguisedChatPacket;

/**
 * Contract for {@code minecraft:disguised_chat}.
 *
 * <p>The packet contains chat content and a bound chat type: a
 * registry-backed decoration, sender name, and optional target name. The
 * protocol does not say who may read it. It is recorded as chat only when
 * every online player received it, so a whisper, a team message or a message
 * a plugin sends to a group never becomes scene data. The text stays
 * eligible for the chat policy of a recording.</p>
 */
final class DisguisedChatPacketDefinition
        extends ClientboundPacketDefinition<NmsReplayPacketRewriter> {

    static final String IDENTIFIER = "minecraft:disguised_chat";

    DisguisedChatPacketDefinition() {
        super(
                IDENTIFIER,
                PacketClassification.configurable(
                        PacketDescriptor.PlaybackScope.SAFE));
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
        String text = ClientboundDisguisedChatPacket.class.cast(decodedPacket)
                .message().getString();
        return CaptureContexts.withChat(base, text);
    }

    /** Chat is not a place: every recording of the world accepts it. */
    @Override
    public SceneTrack sceneTrack() {
        return SceneTrack.GLOBAL;
    }

    /** The server builds equal bytes for every recipient that hides the sender; the chat type is part of them. */
    @Override
    public RecipientCopies recipientCopies() {
        return RecipientCopies.deliveredToAllPlayers();
    }
}
