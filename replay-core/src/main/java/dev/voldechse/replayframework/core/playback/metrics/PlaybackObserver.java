package dev.voldechse.replayframework.core.playback.metrics;

import dev.voldechse.replayframework.api.playback.PlaybackStatus;

/**
 * What the playback path reports to the measurements of its session.
 *
 * <p>Every method is called by the thread that did the work, is cheap and
 * never throws. Timing is reported per segment and per query, never per
 * frame. {@link #NONE} ignores everything, so code without a session (and
 * tests) needs no measurements.</p>
 */
public interface PlaybackObserver {

    /** Ignores every report. */
    PlaybackObserver NONE = new PlaybackObserver() {
    };

    /**
     * The session changed its status.
     *
     * @param previous status before
     * @param current status after
     */
    default void statusChanged(PlaybackStatus previous, PlaybackStatus current) {
    }

    /**
     * What interrupted playing. Reported right before the status change to {@link
     * PlaybackStatus#BUFFERING} that it causes. A change without a cause follows a seek or the
     * start and does not count as a stall.
     *
     * @param cause what the playback waits for
     */
    default void bufferingCause(BufferingCause cause) {
    }

    /** What a playing session waits for when it buffers. */
    enum BufferingCause {
        /** Replay data that is not in memory yet. */
        DATA,
        /** The viewer's connection, which has not accepted what was sent. */
        VIEWER
    }

    /**
     * A segment reached memory.
     *
     * @param load what it cost
     */
    default void segmentLoaded(SegmentLoad load) {
    }

    /**
     * A segment was dropped from memory.
     *
     * @param track track ID
     * @param ordinal segment ordinal
     */
    default void segmentEvicted(int track, int ordinal) {
    }

    /**
     * The frames due were queried from memory.
     *
     * @param nanos time of the query
     * @param frames frames it returned
     */
    default void framesQueried(long nanos, int frames) {
    }

    /**
     * Frames were sent to the viewer.
     *
     * @param count frames sent
     * @param lagNanos how far the last of them was behind the playback position
     */
    default void framesEmitted(int count, long lagNanos) {
    }

    /**
     * A buffer of the session opened. Its memory counts towards the session.
     *
     * @param source reports what the buffer holds
     */
    default void bufferOpened(ResidencySource source) {
    }

    /**
     * One segment load, from the request to its frames in memory.
     *
     * @param track track ID
     * @param ordinal segment ordinal
     * @param fetched whether it was fetched from storage rather than found in the disk cache
     * @param cacheNanos time to find or fetch the file
     * @param decodeNanos time to decode it
     * @param insertNanos time to add its frames to the buffer
     * @param frames frames
     * @param storedBytes compressed size
     */
    record SegmentLoad(
            int track,
            int ordinal,
            boolean fetched,
            long cacheNanos,
            long decodeNanos,
            long insertNanos,
            int frames,
            long storedBytes) {

        /** Total time of the load. */
        public long totalNanos() {
            return cacheNanos + decodeNanos + insertNanos;
        }
    }

    /** Reports what one buffer holds in memory. */
    @FunctionalInterface
    interface ResidencySource {
        /**
         * What the buffer holds now.
         *
         * @return its residency, zero once it is closed
         */
        Residency residency();
    }

    /**
     * What a buffer holds in memory.
     *
     * @param segments decoded segments
     * @param frames frames
     * @param accountedBytes bytes it accounts for them
     * @param budgetBytes its memory budget
     */
    record Residency(int segments, long frames, long accountedBytes, long budgetBytes) {

        /** A closed or empty buffer. */
        public static final Residency EMPTY = new Residency(0, 0L, 0L, 0L);
    }
}
