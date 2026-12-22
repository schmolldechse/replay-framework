package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.world;

import static dev.voldechse.replayframework.adapter.paper.packet.clientbound.SimplePacketDefinition.viewerState;

import dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.world.block.BlockPacketDefinitions;
import dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.world.border.BorderPacketDefinitions;
import dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.world.chunk.ChunkPacketDefinitions;
import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import java.util.Collection;
import java.util.List;
import java.util.stream.Stream;

/** The world packets of Minecraft 26.2 and what the framework does with each of them. */
public final class WorldPacketDefinitions {

    private static final List<ClientboundPacketDefinition<NmsReplayPacketRewriter>> DEFINITIONS = Stream.of(
                    BlockPacketDefinitions.definitions(),
                    BorderPacketDefinitions.definitions(),
                    ChunkPacketDefinitions.definitions(),
                    List.<ClientboundPacketDefinition<NmsReplayPacketRewriter>>of(
                            viewerState("change_difficulty"),
                            new GameEventPacketDefinition(),
                            viewerState("game_rule_values"),
                            new LevelEventPacketDefinition(),
                            new MapItemDataPacketDefinition(),
                            new SetDefaultSpawnPositionPacketDefinition(),
                            new SetTimePacketDefinition(),
                            viewerState("update_tags")))
            .flatMap(Collection::stream)
            .toList();

    private WorldPacketDefinitions() {
    }

    public static List<ClientboundPacketDefinition<NmsReplayPacketRewriter>> definitions() {
        return DEFINITIONS;
    }
}
