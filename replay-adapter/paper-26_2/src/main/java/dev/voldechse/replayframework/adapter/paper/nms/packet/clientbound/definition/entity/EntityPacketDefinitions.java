package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.entity;

import dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.entity.movement.MovementPacketDefinitions;
import dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.entity.state.EntityStatePacketDefinitions;
import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import java.util.Collection;
import java.util.List;
import java.util.stream.Stream;

/** The entity packets of Minecraft 26.2 and what the framework does with each of them. */
public final class EntityPacketDefinitions {

    private static final List<ClientboundPacketDefinition<NmsReplayPacketRewriter>> DEFINITIONS = Stream.of(
                    MovementPacketDefinitions.definitions(),
                    EntityStatePacketDefinitions.definitions(),
                    List.<ClientboundPacketDefinition<NmsReplayPacketRewriter>>of(
                            new AddEntityPacketDefinition(),
                            new RemoveEntitiesPacketDefinition()))
            .flatMap(Collection::stream)
            .toList();

    private EntityPacketDefinitions() {
    }

    public static List<ClientboundPacketDefinition<NmsReplayPacketRewriter>> definitions() {
        return DEFINITIONS;
    }
}
