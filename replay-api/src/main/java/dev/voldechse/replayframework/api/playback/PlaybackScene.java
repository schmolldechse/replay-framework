package dev.voldechse.replayframework.api.playback;

import dev.voldechse.replayframework.api.replay.content.RecordedEntity;
import dev.voldechse.replayframework.api.replay.content.ReplayMoment;
import java.util.List;
import java.util.Optional;
import net.kyori.adventure.key.Key;

/**
 * What a playback showed its viewer at one position: an immutable copy, so
 * the world, the entities and the {@link #moment()} of the replay belong
 * together however the playback moves on. Ask {@link PlaybackSession#scene()}
 * again for a newer one.
 *
 * <p>While the playback seeks, a scene is the one that was shown before the
 * seek; once the seek completes, a new scene shows the target position.</p>
 */
public interface PlaybackScene {

    /**
     * Returns the replay at the position this scene shows: the position every
     * frame up to which was handed to the viewer. It knows what the viewer
     * does not see, such as the players of other worlds, inventories and the
     * contents of containers.
     *
     * @return the replay at the shown position
     */
    ReplayMoment moment();

    /**
     * Returns the recorded world the viewer watches. A replay can span several
     * worlds; the viewer's client shows one of them at a time.
     *
     * @return the viewed world
     */
    Key world();

    /**
     * Returns every entity of the viewed world as the viewer's client was
     * shown it.
     *
     * @return the shown entities
     */
    List<RecordedEntity> entities();

    /**
     * Returns what the scene shows of an entity the viewer's client knows by
     * the given ID, for example the entity a viewer clicked.
     *
     * @param clientEntityId the entity ID on the viewer's client
     * @return the recorded entity, empty when the scene has none with this ID
     */
    Optional<RecordedEntity> entity(int clientEntityId);
}
