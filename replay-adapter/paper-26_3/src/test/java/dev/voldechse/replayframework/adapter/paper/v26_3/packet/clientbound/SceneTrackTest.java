package dev.voldechse.replayframework.adapter.paper.v26_3.packet.clientbound;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.SceneTrack;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/** Which packets describe the terrain: a checkpoint of it restores what they change, and nothing else does. */
class SceneTrackTest {

    @Test
    void theTerrainIsMadeOfChunksBlocksAndLight() {
        assertEquals(
                Set.of("minecraft:level_chunk_with_light", "minecraft:forget_level_chunk", "minecraft:light_update",
                        "minecraft:chunks_biomes", "minecraft:block_update", "minecraft:section_blocks_update",
                        "minecraft:block_entity_data"),
                Paper26_3ClientboundPacketCatalog.catalog().definitions().stream()
                        .filter(definition -> definition.sceneTrack() == SceneTrack.TERRAIN)
                        .map(ClientboundPacketDefinition::identifier)
                        .collect(Collectors.toSet()));
    }
}
