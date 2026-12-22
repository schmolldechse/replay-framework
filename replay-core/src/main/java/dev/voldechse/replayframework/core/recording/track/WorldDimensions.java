package dev.voldechse.replayframework.core.recording.track;

import dev.voldechse.replayframework.format.track.type.WorldDimension;
import java.util.Optional;

/**
 * Port to the server for the dimension of a world: the recording stores it
 * with the world's track, so playback knows which viewer world can show it.
 * Implemented by the runtime, because the core knows no Paper worlds.
 *
 * <p>May be called from any thread and must not block on the server thread.</p>
 */
@FunctionalInterface
public interface WorldDimensions {

    /**
     * The dimension of a world.
     *
     * @param world the world's key, as the capture names it
     * @return the dimension, empty when the server has no such world
     */
    Optional<WorldDimension> of(String world);
}
