package dev.voldechse.replayframework.core.playback.viewer;

import dev.voldechse.replayframework.api.playback.RecordedWorld;
import dev.voldechse.replayframework.api.playback.ViewerPlacementException;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.track.TrackSpec;
import dev.voldechse.replayframework.format.track.type.WorldDimension;
import dev.voldechse.replayframework.format.track.type.WorldTrack;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import net.kyori.adventure.key.Key;
import org.bukkit.World;

/**
 * The recorded worlds of a replay and the one rule that decides which live
 * world can show them: the build limits are equal. Every start and every
 * world switch of a playback passes {@link #requireFits}, so no scene is sent
 * to a client of another dimension.
 */
public final class ViewerDimensions {

    private final Map<String, RecordedWorld> worlds;
    private final Supplier<World> viewerWorld;

    public ViewerDimensions(Map<String, RecordedWorld> worlds, Supplier<World> viewerWorld) {
        this.worlds = Map.copyOf(Objects.requireNonNull(worlds, "worlds"));
        this.viewerWorld = Objects.requireNonNull(viewerWorld, "viewerWorld");
    }

    /** The recorded worlds of a manifest, in manifest order. */
    public static Map<String, RecordedWorld> recordedWorlds(ReplayManifest manifest) {
        Map<String, RecordedWorld> worlds = new LinkedHashMap<>();
        for (TrackSpec track : manifest.tracks()) {
            if (track instanceof WorldTrack world) {
                worlds.put(world.world(), recorded(world.world(), world.dimension()));
            }
        }
        return worlds;
    }

    private static RecordedWorld recorded(String world, WorldDimension dimension) {
        return new RecordedWorld(Key.key(world), dimension.type(), dimension.minY(), dimension.height());
    }

    public Optional<RecordedWorld> find(String world) {
        return Optional.ofNullable(worlds.get(world));
    }

    public Collection<RecordedWorld> all() {
        return worlds.values();
    }

    /** The world the viewer is in now must show the recorded world. */
    public void requireFits(RecordedWorld recorded) {
        requireFits(recorded, viewerWorld.get());
    }

    /**
     * @throws ViewerPlacementException when the world's build limits differ from the recorded ones
     */
    public static void requireFits(RecordedWorld recorded, World world) {
        if (!recorded.fits(world)) {
            throw new ViewerPlacementException(recorded.describeMismatch(world));
        }
    }
}
