package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.world.border;

import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import java.util.List;

/** The packets of Minecraft 26.2 about the world border. */
public final class BorderPacketDefinitions {

    private static final List<ClientboundPacketDefinition<NmsReplayPacketRewriter>> DEFINITIONS = List.of(
            new InitializeBorderPacketDefinition(),
            new SetBorderCenterPacketDefinition(),
            new SetBorderLerpSizePacketDefinition(),
            new SetBorderSizePacketDefinition(),
            new SetBorderWarningDelayPacketDefinition(),
            new SetBorderWarningDistancePacketDefinition());

    private BorderPacketDefinitions() {
    }

    public static List<ClientboundPacketDefinition<NmsReplayPacketRewriter>> definitions() {
        return DEFINITIONS;
    }
}
