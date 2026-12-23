package dev.voldechse.replayframework.core.playback.viewer;

import dev.voldechse.replayframework.api.playback.ViewerPlacementException;
import dev.voldechse.replayframework.api.replay.content.RecordedWorld;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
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

    /**
     * @param worlds the recorded worlds by their key, in the order of the replay
     * @param viewerWorld the world the viewer is in now
     */
    public ViewerDimensions(Map<String, RecordedWorld> worlds, Supplier<World> viewerWorld) {
        this.worlds = Collections.unmodifiableMap(new LinkedHashMap<>(worlds));
        this.viewerWorld = Objects.requireNonNull(viewerWorld, "viewerWorld");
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
