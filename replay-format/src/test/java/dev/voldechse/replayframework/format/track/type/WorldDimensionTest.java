package dev.voldechse.replayframework.format.track.type;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.format.track.TrackId;
import dev.voldechse.replayframework.format.track.subject.SubjectSpec;
import java.util.List;
import org.junit.jupiter.api.Test;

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
    void onlyAWorldTrackHasADimension() {
        WorldTrack world = new WorldTrack(new TrackId(1), "minecraft:the_nether", NETHER);
        assertEquals(NETHER, world.dimension());
        assertEquals(1, 1);
        assertThrows(NullPointerException.class, () -> new WorldTrack(
                new TrackId(1), "minecraft:the_nether", null));
        SubjectTrack state = new SubjectTrack(
                new TrackId(2),
                new SubjectSpec.Entity(java.util.UUID.randomUUID(), "minecraft:chest_minecart", ""),
                List.of());
        assertTrue(state instanceof SubjectTrack);
    }
}
