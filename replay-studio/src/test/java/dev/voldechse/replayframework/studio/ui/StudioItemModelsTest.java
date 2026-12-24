package dev.voldechse.replayframework.studio.ui;

import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StudioItemModelsTest {

    private final StudioItemModels models = StudioItemModels.create();

    @Test
    void definesEveryActionOnceInItsOwnHotbarSlot() {
        Set<Integer> slots = new HashSet<>();
        for (StudioItemModels.HotbarAction action : StudioItemModels.HotbarAction.values()) {
            StudioItemModels.ItemDefinition definition = models.item(action);
            assertEquals(action, definition.action());
            assertTrue(definition.slot() >= 0 && definition.slot() <= 8, action.toString());
            assertTrue(slots.add(definition.slot()), "slot of " + action);
        }
        assertEquals(StudioItemModels.HotbarAction.values().length, models.hotbar().items().size());
    }

    @Test
    void seeksTenSeconds() {
        assertEquals(10, models.hotbar().rewindSeconds());
        assertEquals(10, models.hotbar().forwardSeconds());
    }

    @Test
    void theSpeedItemHasAModelForEverySpeed() {
        StudioItemModels.ItemDefinition speed = models.item(StudioItemModels.HotbarAction.SPEED_CYCLE);
        for (PlaybackSpeed value : PlaybackSpeed.values()) {
            assertTrue(speed.speedModels().containsKey(value), value.toString());
        }
        assertEquals("replay_studio:speed_4",
                speed.speedModels().get(PlaybackSpeed.QUADRUPLE).itemModelKey().orElseThrow());
    }

    @Test
    void theToggleShowsPauseWhilePlayingAndPlayOtherwise() {
        StudioItemModels.ItemDefinition toggle = models.item(StudioItemModels.HotbarAction.TOGGLE_PLAY);
        assertEquals(Optional.of("replay_studio:pause"), toggle.model().flatMap(asset -> asset.itemModelKey()));
        assertEquals(Optional.of("replay_studio:play"), toggle.alternateModel().flatMap(asset -> asset.itemModelKey()));
    }
}
