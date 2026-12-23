package dev.voldechse.replayframework.api.replay.content;

import dev.voldechse.replayframework.api.id.ReplayId;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;

/**
 * A replay opened for reading. It answers what was recorded at any position,
 * without a viewer and without a playback: nobody has to be online.
 *
 * <p>There is nothing to close. The object holds memory only, a few of the
 * parts it read last, and gives it back once nobody refers to it anymore.
 * When the replay is deleted, that memory is dropped too, and every question
 * asked from then on fails with {@link
 * dev.voldechse.replayframework.api.replay.ReplayNotFoundException}.</p>
 *
 * @since 1.0
 */
public interface RecordedReplay {

    /**
     * Returns the replay that was opened.
     *
     * @return replay identifier
     */
    ReplayId replayId();

    /**
     * Returns the time of position zero. A time of the server's clock lies at
     * the position {@code Duration.between(startedAt(), time)}.
     *
     * @return when the recording began
     */
    Instant startedAt();

    /**
     * Returns the length of the replay.
     *
     * @return recorded duration
     */
    Duration duration();

    /**
     * Returns the worlds the replay shows something of. It is empty when
     * nobody was there while it was recorded.
     *
     * @return the recorded worlds
     */
    List<RecordedWorld> worlds();

    /**
     * Returns the players and entities the replay keeps a state of. Each has
     * one only while it was part of the recording; see {@link
     * ReplayMoment#state(RecordedSubject)}.
     *
     * @return the recorded subjects
     */
    List<RecordedSubject> subjects();

    /**
     * Returns what the replay refers to and this server does not have, such as
     * the enchantment of a data pack that was removed since the recording. The
     * replay is read without it. An entry is known once a packet that
     * refers to it was read, so the answer can grow.
     *
     * @return the entries found so far
     * @since 1.0
     */
    Set<MissingEntry> missingEntries();

    /**
     * Returns the replay at a position. Nothing is read until the moment is
     * asked something.
     *
     * @param position a position in the replay; clamped to its duration
     * @return the replay at that position
     * @throws IllegalArgumentException when the position is negative
     */
    ReplayMoment at(Duration position);
}
