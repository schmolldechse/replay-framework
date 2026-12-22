package dev.voldechse.replayframework.core.playback.viewer;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.voldechse.replayframework.api.playback.RecordedWorld;
import dev.voldechse.replayframework.api.playback.ViewerPlacementException;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.track.TrackId;
import dev.voldechse.replayframework.format.track.type.GlobalTrack;
import dev.voldechse.replayframework.format.track.type.WorldDimension;
import dev.voldechse.replayframework.format.track.type.WorldTrack;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import net.kyori.adventure.key.Key;
import org.bukkit.World;
import org.junit.jupiter.api.Test;

class ViewerDimensionsTest {

    private static final String SHA = "0".repeat(64);
    private static final RecordedWorld NETHER =
            new RecordedWorld(Key.key("minecraft:the_nether"), "minecraft:the_nether", 0, 256);

    @Test
    void theRecordedWorldsComeFromTheWorldTracksInManifestOrder() {
        ReplayManifest manifest = ReplayManifest.of(
                "123e4567-e89b-12d3-a456-426614174000", "paper-26.2", 775, "registry", 1, 0L, BarrierTimeline.ofTimes(List.of(0L)),
                List.of(new GlobalTrack(new TrackId(0)),
                        new WorldTrack(new TrackId(1), "minecraft:the_nether", new WorldDimension("minecraft:the_nether", 0, 256)),
                        new WorldTrack(new TrackId(2), "minecraft:overworld", new WorldDimension("minecraft:overworld", -64, 384))),
                List.of(index(0), index(1), index(2)));

        Map<String, RecordedWorld> worlds = ViewerDimensions.recordedWorlds(manifest);

        assertEquals(List.of("minecraft:the_nether", "minecraft:overworld"), List.copyOf(worlds.keySet()));
        assertEquals(NETHER, worlds.get("minecraft:the_nether"));
        assertEquals(new RecordedWorld(Key.key("minecraft:overworld"), "minecraft:overworld", -64, 384),
                worlds.get("minecraft:overworld"));
    }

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

    private static ReplayManifest.ArtifactFile index(int track) {
        return new ReplayManifest.ArtifactFile(
                ReplayManifest.ArtifactType.INDEX, "tracks/" + track + "/index.bin", 18L, SHA);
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
