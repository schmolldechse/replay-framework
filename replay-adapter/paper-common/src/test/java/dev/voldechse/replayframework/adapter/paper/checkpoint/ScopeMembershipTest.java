package dev.voldechse.replayframework.adapter.paper.checkpoint;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.api.recording.BlockPosition;
import dev.voldechse.replayframework.api.recording.CuboidRegion;
import dev.voldechse.replayframework.api.recording.RecordingScope;
import net.kyori.adventure.key.Key;
import org.junit.jupiter.api.Test;

class ScopeMembershipTest {

    private static final Key OVERWORLD = Key.key("minecraft:overworld");
    private static final Key NETHER = Key.key("minecraft:the_nether");

    @Test
    void anEmptyScopeContainsEveryPosition() {
        assertTrue(ScopeMembership.contains(RecordingScope.builder().build(), "minecraft:overworld", 0, 0, 0));
    }

    @Test
    void aWorldScopeRejectsAnotherWorld() {
        RecordingScope scope = RecordingScope.builder().addWorld(OVERWORLD).build();

        assertTrue(ScopeMembership.contains(scope, "minecraft:overworld", 100.5, 64.0, 2.5));
        assertFalse(ScopeMembership.contains(scope, "minecraft:the_nether", 100.5, 64.0, 2.5));
    }

    @Test
    void aRegionScopeUsesTheFlooredPlayerPosition() {
        RecordingScope scope = RecordingScope.builder()
                .addRegion(new CuboidRegion(
                        OVERWORLD, new BlockPosition(0, 60, 0), new BlockPosition(16, 100, 16)))
                .build();

        assertTrue(ScopeMembership.contains(scope, "minecraft:overworld", 0.5, 64.0, 16.9));
        assertFalse(ScopeMembership.contains(scope, "minecraft:overworld", 17.5, 64.0, 2.5));
        assertFalse(ScopeMembership.contains(scope, "minecraft:overworld", 10.5, 101.0, 10.5));
        assertFalse(ScopeMembership.contains(scope, "minecraft:the_nether", 10.5, 64.0, 10.5));
    }

    @Test
    void aWorldAndRegionScopeRequiresBoth() {
        RecordingScope scope = RecordingScope.builder()
                .addWorld(OVERWORLD)
                .addRegion(new CuboidRegion(
                        OVERWORLD, new BlockPosition(0, 60, 0), new BlockPosition(16, 100, 16)))
                .build();

        assertTrue(ScopeMembership.contains(scope, "minecraft:overworld", 8.5, 64.0, 8.5));
        assertFalse(ScopeMembership.contains(scope, "minecraft:overworld", 32.5, 64.0, 8.5));
        assertFalse(ScopeMembership.contains(scope, "minecraft:the_nether", 8.5, 64.0, 8.5));
    }
}
