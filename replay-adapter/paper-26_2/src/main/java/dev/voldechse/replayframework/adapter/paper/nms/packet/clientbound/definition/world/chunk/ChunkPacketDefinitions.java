package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.world.chunk;

import static dev.voldechse.replayframework.adapter.paper.packet.clientbound.SimplePacketDefinition.viewerStateByView;

import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import java.util.List;

/** The packets of Minecraft 26.2 about chunks, their light and what the client keeps loaded. */
public final class ChunkPacketDefinitions {

    private static final List<ClientboundPacketDefinition<NmsReplayPacketRewriter>> DEFINITIONS = List.of(
            new ChunksBiomesPacketDefinition(),
            new ForgetLevelChunkPacketDefinition(),
            new LevelChunkWithLightPacketDefinition(),
            new LightUpdatePacketDefinition(),
            viewerStateByView("set_chunk_cache_center"),
            viewerStateByView("set_chunk_cache_radius"),
            new SetSimulationDistancePacketDefinition());

    private ChunkPacketDefinitions() {
    }

    public static List<ClientboundPacketDefinition<NmsReplayPacketRewriter>> definitions() {
        return DEFINITIONS;
    }
}
