package dev.voldechse.replayframework.studio.viewer;

import dev.voldechse.replayframework.api.replay.content.RecordedWorld;
import net.kyori.adventure.key.Key;
import org.bukkit.World;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ViewerWorldsTest {

    @Test
    void aViewerWorldIsCreatedForTheRecordedDimensionType() {
        assertEquals(World.Environment.NORMAL, environmentOf("minecraft:overworld"));
        assertEquals(World.Environment.NORMAL, environmentOf("minecraft:overworld_caves"));
        assertEquals(World.Environment.NETHER, environmentOf("minecraft:the_nether"));
        assertEquals(World.Environment.THE_END, environmentOf("minecraft:the_end"));
    }

    @Test
    void aDimensionTypeStudioCannotCreateIsRefusedInsteadOfGuessed() {
        assertThrows(IllegalArgumentException.class, () -> environmentOf("mypack:sky_islands"));
    }

    private static World.Environment environmentOf(String dimensionType) {
        return ViewerWorlds.environmentOf(new RecordedWorld(Key.key("minecraft:somewhere"), dimensionType, 0, 256));
    }
}
