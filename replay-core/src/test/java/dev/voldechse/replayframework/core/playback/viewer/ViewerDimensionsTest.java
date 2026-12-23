package dev.voldechse.replayframework.core.playback.viewer;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.voldechse.replayframework.api.playback.ViewerPlacementException;
import dev.voldechse.replayframework.api.replay.content.RecordedWorld;
import java.lang.reflect.Proxy;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.kyori.adventure.key.Key;
import org.bukkit.World;
import org.junit.jupiter.api.Test;

class ViewerDimensionsTest {

    private static final RecordedWorld NETHER =
            new RecordedWorld(Key.key("minecraft:the_nether"), "minecraft:the_nether", 0, 256);

    @Test
    void aWorldWithTheRecordedBuildLimitsShowsTheRecordedWorld() {
        assertDoesNotThrow(() -> ViewerDimensions.requireFits(NETHER, world("custom_nether", 0, 256)));
    }

    @Test
    void anOverworldCannotShowTheNetherAndTheMessageSaysWhy() {
        ViewerPlacementException mismatch = assertThrows(
                ViewerPlacementException.class,
                () -> ViewerDimensions.requireFits(NETHER, world("world", -64, 384)));

        assertEquals(true, mismatch.getMessage().contains("the_nether"), mismatch.getMessage());
        assertEquals(true, mismatch.getMessage().contains("world"), mismatch.getMessage());
    }

    @Test
    void theCurrentViewerWorldDecidesAtTheMomentOfTheCheck() {
        World[] current = {world("world", -64, 384)};
        ViewerDimensions dimensions = new ViewerDimensions(Map.of("minecraft:the_nether", NETHER), () -> current[0]);

        assertThrows(ViewerPlacementException.class, () -> dimensions.requireFits(NETHER));
        current[0] = world("nether_viewer", 0, 256);
        assertDoesNotThrow(() -> dimensions.requireFits(NETHER));
    }

    /** A fixed placement shows the first recorded world that fits, so the first must be the replay's first. */
    @Test
    void theWorldsKeepTheirOrder() {
        Map<String, RecordedWorld> worlds = new LinkedHashMap<>();
        for (int index = 0; index < 20; index++) {
            String key = "minecraft:world_" + index;
            worlds.put(key, new RecordedWorld(Key.key(key), "minecraft:the_nether", 0, 256));
        }

        assertEquals(List.copyOf(worlds.keySet()),
                new ViewerDimensions(worlds, () -> null).all().stream().map(world -> world.key().asString()).toList());
    }

    private static World world(String name, int minHeight, int height) {
        return (World) Proxy.newProxyInstance(
                World.class.getClassLoader(), new Class<?>[]{World.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getName" -> name;
                    case "getMinHeight" -> minHeight;
                    case "getMaxHeight" -> minHeight + height;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }
}
