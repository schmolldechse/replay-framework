package dev.voldechse.replayframework.format.track;

import java.util.Optional;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorldDimensionTest {

    private static final WorldDimension OVERWORLD = new WorldDimension("minecraft:overworld", -64, 384);
    private static final WorldDimension NETHER = new WorldDimension("minecraft:the_nether", 0, 256);

    @Test
    void aClientCanShowTheChunksOfAWorldWithTheSameBuildLimits() {
        assertTrue(OVERWORLD.compatibleWith(new WorldDimension("minecraft:overworld_caves", -64, 384)));
        assertTrue(NETHER.compatibleWith(new WorldDimension("minecraft:the_end", 0, 256)));
    }

    @Test
    void aClientCannotShowTheChunksOfAWorldWithOtherBuildLimits() {
        assertFalse(OVERWORLD.compatibleWith(NETHER));
        assertFalse(NETHER.compatibleWith(OVERWORLD));
        assertFalse(NETHER.compatibleWith(new WorldDimension("minecraft:the_nether", -64, 256)));
    }

    @Test
    void aDimensionIsWholeChunkSectionsOfAnIdentifiedType() {
        assertThrows(IllegalArgumentException.class, () -> new WorldDimension("Overworld", 0, 256));
        assertThrows(IllegalArgumentException.class, () -> new WorldDimension("overworld", 0, 256));
        assertThrows(IllegalArgumentException.class, () -> new WorldDimension("minecraft:overworld", 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new WorldDimension("minecraft:overworld", 0, 250));
        assertThrows(IllegalArgumentException.class, () -> new WorldDimension("minecraft:overworld", -60, 256));
    }

    @Test
    void exactlyTheTrackOfAWorldHasADimension() {
        assertEquals(Optional.of(NETHER), TrackDescriptor.world(1, "minecraft:the_nether", NETHER).dimension());
        assertEquals(Optional.empty(), TrackDescriptor.global(0).dimension());
        assertEquals(Optional.empty(), TrackKey.blockState("minecraft:the_nether").describe(2, "").dimension());
        assertThrows(IllegalArgumentException.class, () -> new TrackDescriptor(
                1, TrackKind.WORLD, Optional.of("minecraft:the_nether"), Optional.empty(), "",
                Optional.empty(), Optional.empty(), java.util.List.of()));
        assertThrows(IllegalArgumentException.class, () -> new TrackDescriptor(
                2, TrackKind.BLOCK_STATE, Optional.of("minecraft:the_nether"), Optional.empty(), "",
                Optional.empty(), Optional.of(NETHER), java.util.List.of()));
    }
}
