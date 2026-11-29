package dev.voldechse.replayframework.api.playback;

import java.time.Duration;
import java.util.Objects;
import java.util.Optional;

/**
 * Read-only measurements of one playback session, for diagnosing slow or
 * stalling playback.
 *
 * <p>Counters run since the session opened. A {@link Timing} gives the
 * last 10 seconds and the last minute. Timing is measured per segment and
 * per frame query, never per frame.</p>
 *
 * @param open time since the session opened
 * @param buffering how often and how long playback waited for data
 * @param segments segment loads and evictions
 * @param buffer what the session holds in memory
 * @param scheduler frame queries and emission
 * @param outbound packets waiting for the viewer's connection
 * @param gc garbage collection while the session was open
 */
public record PlaybackMetrics(
        Duration open,
        Buffering buffering,
        Segments segments,
        Buffer buffer,
        Scheduler scheduler,
        Outbound outbound,
        Gc gc) {

    /** Validates that every group is present. */
    public PlaybackMetrics {
        Objects.requireNonNull(open, "open");
        Objects.requireNonNull(buffering, "buffering");
        Objects.requireNonNull(segments, "segments");
        Objects.requireNonNull(buffer, "buffer");
        Objects.requireNonNull(scheduler, "scheduler");
        Objects.requireNonNull(outbound, "outbound");
        Objects.requireNonNull(gc, "gc");
    }

    /**
     * Buffering episodes. A stall is an episode that interrupted playing;
     * the others follow a seek or the start.
     *
     * @param episodes episodes of every cause
     * @param stalls episodes that interrupted playing
     * @param total time spent buffering
     * @param longest the longest episode
     * @param current how long the running episode lasts so far, if one runs
     */
    public record Buffering(long episodes, long stalls, Duration total, Duration longest, Optional<Duration> current) {
    }

    /**
     * Segment loads and what they cost.
     *
     * @param loads segments decoded into memory
     * @param fetched loads that had to fetch the segment from storage
     * @param evictions segments dropped from memory
     * @param reloadsAfterEviction loads of a segment evicted less than five seconds earlier
     * @param load time from request to frames in memory
     * @param decode time to decode a segment
     * @param insert time to add its frames to the buffer
     */
    public record Segments(
            long loads,
            long fetched,
            long evictions,
            long reloadsAfterEviction,
            Timing load,
            Timing decode,
            Timing insert) {
    }

    /**
     * What the session holds in memory.
     *
     * @param residentSegments decoded segments in memory
     * @param residentFrames frames in memory
     * @param accountedBytes bytes the buffer accounts for them
     * @param budgetBytes the buffer's memory budget
     */
    public record Buffer(int residentSegments, long residentFrames, long accountedBytes, long budgetBytes) {
    }

    /**
     * Frame queries and emission.
     *
     * @param framesEmitted frames sent to the viewer
     * @param framesPerSecond frames sent per second over the last 10 seconds
     * @param query time of one query for the frames due
     * @param lag how far the last emitted frame was behind the playback position
     */
    public record Scheduler(long framesEmitted, double framesPerSecond, Timing query, Duration lag) {
    }

    /**
     * Packets waiting for the viewer's connection, as far as the adapter
     * reports them.
     *
     * @param depth packets waiting now
     * @param peak most packets waiting at once
     */
    public record Outbound(int depth, int peak) {
    }

    /**
     * Garbage collection of the whole server while the session was open.
     *
     * @param collections collections
     * @param pause accumulated collection time
     */
    public record Gc(long collections, Duration pause) {
    }

    /**
     * A duration measured over the last 10 seconds and the last minute.
     *
     * @param total measurements since the session opened
     * @param lastTenSeconds the last 10 seconds
     * @param lastMinute the last minute
     */
    public record Timing(long total, Window lastTenSeconds, Window lastMinute) {
    }

    /**
     * Distribution of the measurements in one window. A window holds at most
     * the latest 65,536 measurements; when more arrive, the count stops there
     * and the distribution is that of the latest ones.
     *
     * @param count measurements, at most 65,536
     * @param min shortest
     * @param median median
     * @param p95 95th percentile
     * @param max longest
     */
    public record Window(long count, Duration min, Duration median, Duration p95, Duration max) {

        /** A window without measurements. */
        public static final Window EMPTY =
                new Window(0, Duration.ZERO, Duration.ZERO, Duration.ZERO, Duration.ZERO);
    }
}
