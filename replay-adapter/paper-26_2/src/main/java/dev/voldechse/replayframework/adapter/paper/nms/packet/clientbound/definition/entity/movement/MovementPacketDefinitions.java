package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.entity.movement;

import static dev.voldechse.replayframework.adapter.paper.packet.clientbound.SimplePacketDefinition.viewerEvent;

import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import java.util.List;

/** The packets of Minecraft 26.2 about where entities are and where they look. */
public final class MovementPacketDefinitions {

    private static final List<ClientboundPacketDefinition<NmsReplayPacketRewriter>> DEFINITIONS = List.of(
            new EntityPositionSyncPacketDefinition(),
            new MoveEntityPosPacketDefinition(),
            new MoveEntityPosRotPacketDefinition(),
            new MoveMinecartAlongTrackPacketDefinition(),
            new MoveEntityRotPacketDefinition(),
            viewerEvent("move_vehicle"),
            new RotateHeadPacketDefinition(),
            new SetEntityMotionPacketDefinition(),
            new TeleportEntityPacketDefinition(),
            new ProjectilePowerPacketDefinition());

    private MovementPacketDefinitions() {
    }

    public static List<ClientboundPacketDefinition<NmsReplayPacketRewriter>> definitions() {
        return DEFINITIONS;
    }
}
