package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.scoreboard;

import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import java.util.List;

/** The scoreboard packets of Minecraft 26.2 and what the framework does with each of them. */
public final class ScoreboardPacketDefinitions {

    private static final List<ClientboundPacketDefinition<NmsReplayPacketRewriter>> DEFINITIONS =
            List.of(
                    new ResetScorePacketDefinition(),
                    new SetDisplayObjectivePacketDefinition(),
                    new SetObjectivePacketDefinition(),
                    new SetPlayerTeamPacketDefinition(),
                    new SetScorePacketDefinition());

    private ScoreboardPacketDefinitions() {}

    public static List<ClientboundPacketDefinition<NmsReplayPacketRewriter>> definitions() {
        return DEFINITIONS;
    }
}
