package dev.voldechse.replayframework.core.replay.removal;

import dev.voldechse.replayframework.api.id.ReplayId;
import java.util.Collection;
import java.util.Optional;

/**
 * Something this server keeps of replays besides the catalog and the stores,
 * such as cached segments or open playbacks. It lives as long as the replay:
 * {@link LocalReplays} drops it when the replay is deleted, here or on
 * another server of the catalog.
 */
public interface LocalReplayData {

    /** The replays something is kept of. */
    Collection<ReplayId> replays();

    /**
     * Removes everything that is kept of a replay; nothing when nothing is.
     * What is in use goes as soon as it is released.
     */
    void drop(ReplayId replay);

    /**
     * Why what is kept of a replay must stay although the catalog does not
     * know the replay, for what exists nowhere else. The text goes to the log.
     */
    default Optional<String> reasonToKeep(ReplayId replay) {
        return Optional.empty();
    }
}
