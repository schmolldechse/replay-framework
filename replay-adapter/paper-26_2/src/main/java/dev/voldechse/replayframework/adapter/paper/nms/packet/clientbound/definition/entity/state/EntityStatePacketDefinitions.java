package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.entity.state;

import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import java.util.List;

/** The packets of Minecraft 26.2 about what entities look like, wear, carry and are tied to. */
public final class EntityStatePacketDefinitions {

    private static final List<ClientboundPacketDefinition<NmsReplayPacketRewriter>> DEFINITIONS = List.of(
            new SetEntityDataPacketDefinition(),
            new SetEntityLinkPacketDefinition(),
            new SetEquipmentPacketDefinition(),
            new SetPassengersPacketDefinition(),
            new UpdateAttributesPacketDefinition());

    private EntityStatePacketDefinitions() {
    }

    public static List<ClientboundPacketDefinition<NmsReplayPacketRewriter>> definitions() {
        return DEFINITIONS;
    }
}
