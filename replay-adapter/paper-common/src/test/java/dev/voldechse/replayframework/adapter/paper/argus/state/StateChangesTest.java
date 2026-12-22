package dev.voldechse.replayframework.adapter.paper.argus.state;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.api.recording.BlockPosition;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class StateChangesTest {

    private static final BlockPosition CHEST = new BlockPosition(1, 64, 1);

    private final StateChanges changes = new StateChanges();

    @Test
    void handsOverEverythingCollectedOnceAndGroupsBlocksByWorld() {
        Object villager = new Object();
        changes.add(new StateChange.Owner(villager));
        changes.add(new StateChange.Owner(villager));
        changes.add(new StateChange.Block("minecraft:overworld", CHEST));
        changes.add(new StateChange.Block("minecraft:overworld", CHEST));
        changes.add(new StateChange.Block("minecraft:the_nether", CHEST));

        StateChanges.Drained drained = changes.drain();

        assertTrue(drained.changed(villager));
        assertFalse(drained.changed(new Object()));
        assertEquals(Map.of(
                "minecraft:overworld", Set.of(CHEST),
                "minecraft:the_nether", Set.of(CHEST)), drained.blocks());
        assertEquals(StateChanges.Drained.NONE.blocks(), changes.drain().blocks());
        assertFalse(changes.drain().changed(villager));
    }
}
