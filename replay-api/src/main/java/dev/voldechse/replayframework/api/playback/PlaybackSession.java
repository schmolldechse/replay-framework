package dev.voldechse.replayframework.api.playback;

import dev.voldechse.replayframework.api.event.ReplayEventPublisher;
import dev.voldechse.replayframework.api.id.PlaybackSessionId;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.replay.content.MissingEntry;
import java.time.Duration;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletionStage;

/**
 * One viewer's independent playback timeline.
 */
public interface PlaybackSession {
    /**
     * Returns this playback session's identifier.
     *
     * @return playback session identifier
     */
    PlaybackSessionId id();

    /**
     * Returns the replay being viewed.
     *
     * @return replay identifier
     */
    ReplayId replayId();

    /**
     * Returns the viewer UUID captured at open time.
     *
     * @return viewer UUID
     */
    UUID viewerId();

    /**
     * Returns an immutable point-in-time timeline snapshot.
     *
     * @return current snapshot
     */
    PlaybackSnapshot snapshot();

    /**
     * Returns the measurements of this session: buffering, segment loads,
     * memory, frame queries and emission.
     *
     * @return current measurements
     */
    PlaybackMetrics metrics();

    /**
     * Returns what the replay refers to and this server does not have, such as
     * the enchantment of a data pack that was removed since the recording. The
     * replay is shown without it. An entry is known once a packet that
     * refers to it was read, so the answer can grow.
     *
     * @return the entries found so far
     * @since 1.0
     */
    Set<MissingEntry> missingEntries();

    /**
     * Requests playback. The call is non-blocking and thread-safe.
     */
    void play();

    /**
     * Requests pause. The call is non-blocking and thread-safe.
     */
    void pause();

    /**
     * Changes the session-local speed without changing position.
     *
     * @param speed supported speed
     */
    void speed(PlaybackSpeed speed);

    /**
     * Seeks to the beginning while preserving the current play intent.
     *
     * @return stage completed with the applied snapshot
     */
    CompletionStage<PlaybackSnapshot> restart();

    /**
     * Seeks to an absolute position. Implementations clamp the target to the
     * replay duration.
     *
     * @param position requested absolute position
     * @return stage completed with the applied snapshot
     */
    CompletionStage<PlaybackSnapshot> seekTo(Duration position);

    /**
     * Seeks relative to the current position. Implementations clamp the target
     * to the replay duration.
     *
     * @param delta relative position change
     * @return stage completed with the applied snapshot
     */
    CompletionStage<PlaybackSnapshot> seekBy(Duration delta);

    /**
     * Returns what the playback showed its viewer, as one consistent copy.
     * The shown entities and the {@linkplain PlaybackScene#moment() moment} of
     * the replay belong to the same position.
     *
     * @return the scene shown now
     */
    PlaybackScene scene();

    /**
     * Switches the viewer to another recorded world and builds its scene at
     * the current position, as a seek does. The switch is one operation:
     * the playback holds back every replay packet, lets {@code move} bring the
     * viewer into a live world that fits the recorded world, checks that
     * world, and only then sends the scene of the new world. Frames of the old
     * world never reach the viewer after it moved, and frames of the new one
     * never before.
     *
     * <p>When {@code move} fails, the viewer stays in the old world, the old
     * scene is built again and the returned stage fails with that failure.
     * When the viewer is in a world that does not fit after {@code move}, the
     * client can no longer be shown any scene and the session fails.</p>
     *
     * @param world a recorded world of the replay
     * @param move moves the viewer, for example by teleporting it
     * @return stage completed with the snapshot in the other world
     * @throws IllegalArgumentException (in the returned stage) when the replay
     *         has no such world
     */
    CompletionStage<PlaybackSnapshot> switchWorld(net.kyori.adventure.key.Key world, WorldMove move);

    /**
     * Closes this session and releases internal playback resources. Repeated
     * calls are idempotent.
     *
     * @return stage completed with a closed snapshot
     */
    CompletionStage<PlaybackSnapshot> close();

    /**
     * Completes when this session has ended, however it ended: closed, run to
     * the end of its owner, or failed. The value is the event that {@link
     * ReplayEventPublisher} reports for this session. For the reasons that are
     * delivered synchronously, dependent actions that were added before run on
     * the delivering thread.
     *
     * @return the end of this session; it never completes exceptionally
     * @since 1.0
     */
    CompletionStage<ReplayEventPublisher.PlaybackCompleted> completion();
}
