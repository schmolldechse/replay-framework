package dev.voldechse.replayframework.adapter.capture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class CoverageTest {

    private static final String OVERWORLD = "minecraft:overworld";
    private static final String NETHER = "minecraft:the_nether";
    private static final Coverage COVERAGE = new Coverage(List.of(
            new Coverage.Area(OVERWORLD, -16, 0, 15, 16), new Coverage.Area(NETHER, 0, 0, 7, 7)));

    @Test
    void nothingContainsNothing() {
        assertFalse(Coverage.NOTHING.contains(OVERWORLD));
        assertFalse(Coverage.NOTHING.contains(OVERWORLD, 0, 0));
        assertEquals(Set.of(), Coverage.NOTHING.worlds());
    }

    @Test
    void aPositionBelongsToTheBlockItIsIn() {
        assertTrue(COVERAGE.contains(OVERWORLD, 15.9, 16.9));
        assertFalse(COVERAGE.contains(OVERWORLD, 16.0, 16.0));
        assertTrue(COVERAGE.contains(OVERWORLD, -15.1, 0.0));
        assertFalse(COVERAGE.contains(OVERWORLD, -16.1, 0.0));
    }

    @Test
    void everyWorldHasItsOwnAreas() {
        assertTrue(COVERAGE.contains(NETHER, 7, 7));
        assertFalse(COVERAGE.contains(NETHER, -1, 7));
        assertEquals(Set.of(OVERWORLD, NETHER), COVERAGE.worlds());
        assertFalse(COVERAGE.contains("minecraft:the_end"));
    }

    @Test
    void anAreaTouchesEveryChunkItReachesInto() {
        Coverage.Area area = COVERAGE.areas(OVERWORLD).getFirst();

        assertTrue(area.touchesChunk(-1, 1));
        assertTrue(area.touchesChunk(0, 0));
        assertFalse(area.touchesChunk(1, 0));
        assertFalse(area.touchesChunk(0, 2));
    }
}
