package dev.voldechse.replayframework.studio.ui;

import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import java.util.Optional;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class StudioItemModelsTest {

    @Test
    void parsesImmutableHotbarConfiguration() {
        StudioItemModels models = StudioItemModels.parse(validConfiguration(), "test-config.json");

        assertEquals(10, models.hotbar().rewindSeconds());
        assertEquals(
                "replay_studio:speed_4",
                models.item(StudioItemModels.HotbarAction.SPEED_CYCLE)
                        .speedModels()
                        .get(PlaybackSpeed.QUADRUPLE)
                        .itemModelKey()
                        .orElseThrow());
        assertEquals(
                Optional.of("replay_studio:play"),
                models.item(StudioItemModels.HotbarAction.TOGGLE_PLAY)
                        .alternateModel()
                        .flatMap(asset -> asset.itemModelKey()));
    }

    @Test
    void rejectsUnknownModelsWithConfigurationPath() {
        String invalid = validConfiguration().replace(
                "replay_studio:leave",
                "replay_studio:not-present");

        IllegalArgumentException failure = assertThrows(
                IllegalArgumentException.class,
                () -> StudioItemModels.parse(invalid, "test-config.json"));

        assertEquals(true, failure.getMessage().contains("test-config.json"));
    }

    private static String validConfiguration() {
        return """
                {
                  "hotbar": {
                    "rewindSeconds": 10,
                    "forwardSeconds": 10,
                    "items": [
                      {"action":"TOGGLE_PLAY","slot":0,"material":"CLOCK","model":"replay_studio:pause","alternateModel":"replay_studio:play"},
                      {"action":"REWIND","slot":1,"material":"CLOCK","model":"replay_studio:rewind"},
                      {"action":"FORWARD","slot":2,"material":"CLOCK","model":"replay_studio:forward"},
                      {"action":"RESTART","slot":3,"material":"CLOCK","model":"replay_studio:restart"},
                      {"action":"SPEED_CYCLE","slot":4,"material":"CLOCK","model":"replay_studio:speed_1","speedModels":{"0.25":"replay_studio:speed_0_25","0.5":"replay_studio:speed_0_5","1":"replay_studio:speed_1","2":"replay_studio:speed_2","4":"replay_studio:speed_4"}},
                      {"action":"PLAYERS","slot":6,"material":"PLAYER_HEAD"},
                      {"action":"LEAVE","slot":8,"material":"BARRIER","model":"replay_studio:leave"}
                    ]
                  }
                }
                """;
    }
}
