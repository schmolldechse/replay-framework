package dev.voldechse.replayframework.api.replay.content;

import dev.voldechse.replayframework.api.recording.BlockPosition;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletionStage;
import net.kyori.adventure.key.Key;

/**
 * A replay at one position, as it was recorded. Every answer belongs to that
 * position, whenever it is asked for.
 *
 * <p>The answers are read from the recording and are therefore asynchronous.
 * They fail with {@link
 * dev.voldechse.replayframework.api.replay.ReplayNotFoundException} once the
 * replay was deleted.</p>
 *
 * @since 1.0
 */
public interface ReplayMoment {

    /**
     * Returns the position the answers belong to.
     *
     * @return the position in the replay
     */
    Duration position();

    /**
     * Returns every player the replay knows at this position, sorted by name,
     * with its location in whichever recorded world it is.
     *
     * @return stage completed with the players
     */
    CompletionStage<List<RecordedPlayer>> players();

    /**
     * Returns every entity of a recorded world, players included.
     *
     * @param world a recorded world
     * @return stage completed with the entities; empty when the replay does
     *         not have the world
     */
    CompletionStage<List<RecordedEntity>> entities(Key world);

    /**
     * Returns the state of a subject, such as a player's inventory or the
     * content of a chested llama.
     *
     * @param subject a player or an entity of the replay
     * @return stage completed with the state; empty when the subject was not
     *         part of the recording at this position
     */
    CompletionStage<Optional<SubjectState>> state(RecordedSubject subject);

    /**
     * Returns the state of a block, such as the contents of a chest, barrel,
     * furnace or hopper, as a {@link SubjectState} with a {@link
     * SubjectState#CONTAINER} section. Both halves of a double chest are
     * returned as one container of 54 slots.
     *
     * @param world the recorded world
     * @param block the block's position
     * @return stage completed with the state; empty when the recording has no
     *         such block at this position
     */
    CompletionStage<Optional<SubjectState>> container(Key world, BlockPosition block);
}
