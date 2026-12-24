package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.chat;

import static dev.voldechse.replayframework.adapter.paper.packet.clientbound.SimplePacketDefinition.viewerEvent;
import static dev.voldechse.replayframework.adapter.paper.packet.clientbound.SimplePacketDefinition.viewerState;

import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import java.util.List;

/** The chat packets of Minecraft 26.2 and what the framework does with each of them. */
public final class ChatPacketDefinitions {

    private static final List<ClientboundPacketDefinition<NmsReplayPacketRewriter>> DEFINITIONS =
            List.of(
                    viewerState("custom_chat_completions"),
                    viewerEvent("delete_chat"),
                    new DisguisedChatPacketDefinition(),
                    new PlayerChatPacketDefinition(),
                    new SystemChatPacketDefinition());

    private ChatPacketDefinitions() {}

    public static List<ClientboundPacketDefinition<NmsReplayPacketRewriter>> definitions() {
        return DEFINITIONS;
    }
}
