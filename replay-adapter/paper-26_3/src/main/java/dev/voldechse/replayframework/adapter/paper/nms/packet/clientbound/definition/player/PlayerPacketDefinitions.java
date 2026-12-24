package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.player;

import static dev.voldechse.replayframework.adapter.paper.packet.clientbound.SimplePacketDefinition.recipientState;
import static dev.voldechse.replayframework.adapter.paper.packet.clientbound.SimplePacketDefinition.viewerEvent;
import static dev.voldechse.replayframework.adapter.paper.packet.clientbound.SimplePacketDefinition.viewerState;

import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import java.util.List;

/** The player packets of Minecraft 26.3 and what the framework does with each of them. */
public final class PlayerPacketDefinitions {

    private static final List<ClientboundPacketDefinition<NmsReplayPacketRewriter>> DEFINITIONS =
            List.of(
                    viewerState("award_stats"),
                    viewerState("post_effects"),
                    viewerState("player_abilities"),
                    viewerEvent("player_combat_end"),
                    viewerEvent("player_combat_enter"),
                    viewerEvent("player_combat_kill"),
                    new PlayerInfoRemovePacketDefinition(),
                    new PlayerInfoUpdatePacketDefinition(),
                    viewerEvent("player_look_at"),
                    viewerState("player_position"),
                    viewerState("player_rotation"),
                    new RespawnPacketDefinition(),
                    viewerState("set_camera"),
                    recipientState("set_experience"),
                    recipientState("set_health"),
                    viewerState("set_held_slot"),
                    viewerState("update_advancements"));

    private PlayerPacketDefinitions() {}

    public static List<ClientboundPacketDefinition<NmsReplayPacketRewriter>> definitions() {
        return DEFINITIONS;
    }
}
