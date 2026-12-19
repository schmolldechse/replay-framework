package dev.voldechse.replayframework.api.playback;

import dev.voldechse.replayframework.api.recording.BlockPosition;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletionStage;
import net.kyori.adventure.key.Key;

/**
 * What a playback showed its viewer at one position: an immutable copy, so
 * the position, the entities, the players and every state asked for belong
 * together however the playback moves on. Ask {@link PlaybackSession#scene()}
 * again for a newer one.
 *
 * <p>While the playback seeks, a scene is the one that was shown before the
 * seek; once the seek completes, a new scene shows the target position.</p>
 */
public interface PlaybackScene {

    /**
     * Returns the position every frame up to which was handed to the viewer.
     *
     * @return the position this scene shows
     */
    Duration position();

    /**
     * Returns the recorded world the viewer watches. A replay can span several
     * worlds; the viewer's client shows one of them at a time.
     *
     * @return the viewed world
     */
    Key world();

    /** Returns every entity of the viewed world at {@link #position()}. */
    List<RecordedEntity> entities();

    /**
     * Returns what the scene shows of an entity the viewer's client knows by
     * the given ID, for example the entity a viewer clicked.
     *
     * @param clientEntityId the entity ID on the viewer's client
     */
    Optional<RecordedEntity> entity(int clientEntityId);

    /**
     * Returns every player of the replay with its location at {@link
     * #position()}, across all recorded worlds. Players in worlds the viewer
     * does not watch are read from those worlds' recordings, so the result is
     * asynchronous.
     */
    CompletionStage<List<RecordedPlayer>> players();

    /**
     * Returns the state of a subject at {@link #position()}, such as a
     * player's inventory or the content of a chested llama. Empty when the
     * subject is not part of the replay at this position.
     *
     * @param subject a player or an entity of the replay
     */
    CompletionStage<Optional<SubjectState>> state(RecordedSubject subject);

    /**
     * Returns the state of a block at {@link #position()}, such as the
     * contents of a chest, barrel, furnace or hopper, as a {@link SubjectState}
     * with a {@link SubjectState#CONTAINER} section. Both halves of a double
     * chest are returned as one container of 54 slots. Empty when the
     * recording has no such block at this position.
     *
     * @param world the recorded world
     * @param position the block's position
     */
    CompletionStage<Optional<SubjectState>> container(Key world, BlockPosition position);
}
