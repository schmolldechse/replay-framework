package dev.voldechse.replayframework.adapter.paper.v26_2.packet.clientbound.definition.chat;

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
import dev.voldechse.replayframework.adapter.paper.v26_2.playback.Paper26_2ReplayPacketRewriter;
import dev.voldechse.replayframework.api.recording.ChatKind;
import java.util.Optional;
import net.minecraft.network.protocol.game.ClientboundDisguisedChatPacket;

/**
 * Contract for {@code minecraft:disguised_chat}.
 *
 * <p>The packet contains chat content and a bound chat type: a
 * registry-backed decoration, sender name, and optional target name. Whether
 * a message becomes public scene chat depends on recipient coverage and the
 * recording's chat policy; vanilla private types are never public.</p>
 */
final class Id033DisguisedChatPacketDefinition
        extends ClientboundPacketDefinition<Paper26_2ReplayPacketRewriter> {

    static final int PACKET_ID = 0x21;
    static final String IDENTIFIER = "minecraft:disguised_chat";

    Id033DisguisedChatPacketDefinition() {
        super(
                PACKET_ID,
                IDENTIFIER,
                PacketClassification.ephemeral(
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
        ClientboundDisguisedChatPacket packet =
                ClientboundDisguisedChatPacket.class.cast(decodedPacket);
        String text = packet.message().getString();
        return CaptureContexts.withChat(base, text, new CaptureChat(
                ChatKind.DISGUISED,
                Optional.empty(),
                Optional.of(packet.chatType().name().getString()),
                VanillaChatRules.chatTypeKey(packet.chatType()),
                VanillaChatRules.isPrivateType(packet.chatType()),
                false));
    }

    /** Chat is not a place: every recording of the world evaluates its coverage. */
    @Override
    public boolean worldWide() {
        return true;
    }

    @Override
    protected PacketRewriteResult rewriteSafe(
            Object decodedPacket,
            Paper26_2ReplayPacketRewriter context) {
        return VanillaChatRules.isPrivateType(
                        ClientboundDisguisedChatPacket.class.cast(decodedPacket).chatType())
                ? PacketRewriteResult.drop("chat message was addressed to selected players")
                : PacketRewriteResult.send(decodedPacket);
    }

    /** The server builds equal bytes for every recipient that hides the sender. */
    @Override
    public PacketDelivery packetDelivery() {
        return PacketDelivery.identicalPayload(CaptureAudience.CHAT);
    }
}
