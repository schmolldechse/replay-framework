package dev.voldechse.replayframework.api.playback;

import dev.voldechse.replayframework.api.replay.content.RecordedWorld;
import java.util.concurrent.CompletionStage;
import org.bukkit.World;

/**
 * Supplies the live world a viewer watches a recorded world in. The playback
 * asks for it when it knows which recorded world it shows first, so an
 * integration creates a world of the right dimension instead of guessing one
 * before the replay is open.
 */
@FunctionalInterface
public interface ViewerWorlds {

    /**
     * Returns a live world the viewer can watch the recorded world in. The
     * playback rejects a world whose build limits differ from the recorded
     * dimension's, see {@link RecordedWorld#fits(World)}.
     *
     * @param recorded the recorded world the playback shows
     * @return a loaded world
     */
    CompletionStage<World> worldFor(RecordedWorld recorded);
}
