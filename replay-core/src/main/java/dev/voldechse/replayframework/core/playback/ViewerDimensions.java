package dev.voldechse.replayframework.core.playback;

import dev.voldechse.replayframework.api.playback.RecordedWorld;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.track.TrackDescriptor;
import dev.voldechse.replayframework.format.track.TrackKind;
import dev.voldechse.replayframework.format.track.WorldDimension;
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
final class ViewerDimensions {

    private final Map<String, RecordedWorld> worlds;
    private final Supplier<World> viewerWorld;

    ViewerDimensions(Map<String, RecordedWorld> worlds, Supplier<World> viewerWorld) {
        this.worlds = Map.copyOf(Objects.requireNonNull(worlds, "worlds"));
        this.viewerWorld = Objects.requireNonNull(viewerWorld, "viewerWorld");
    }

    /** The recorded worlds of a manifest, in manifest order. */
    static Map<String, RecordedWorld> recordedWorlds(ReplayManifest manifest) {
        Map<String, RecordedWorld> worlds = new LinkedHashMap<>();
        for (TrackDescriptor track : manifest.tracks()) {
            if (track.kind() == TrackKind.WORLD) {
                worlds.put(track.world().orElseThrow(), recorded(track.world().orElseThrow(),
                        track.dimension().orElseThrow()));
            }
        }
        return worlds;
    }

    private static RecordedWorld recorded(String world, WorldDimension dimension) {
        return new RecordedWorld(Key.key(world), dimension.type(), dimension.minY(), dimension.height());
    }

    Optional<RecordedWorld> find(String world) {
        return Optional.ofNullable(worlds.get(world));
    }

    Collection<RecordedWorld> all() {
        return worlds.values();
    }

    /** The world the viewer is in now must show the recorded world. */
    void requireFits(RecordedWorld recorded) {
        requireFits(recorded, viewerWorld.get());
    }

    /**
     * @throws DimensionMismatchException when the world's build limits differ from the recorded ones
     */
    static void requireFits(RecordedWorld recorded, World world) {
        if (!recorded.fits(world)) {
            throw new DimensionMismatchException(recorded.describeMismatch(world));
        }
    }

    /** A viewer's world cannot show a recorded world; no scene was sent to a client that would reject it. */
    static final class DimensionMismatchException extends IllegalStateException {
        DimensionMismatchException(String message) {
            super(message);
        }
    }
}
