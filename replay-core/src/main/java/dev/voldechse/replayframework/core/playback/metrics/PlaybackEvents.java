package dev.voldechse.replayframework.core.playback.metrics;

import jdk.jfr.Category;
import jdk.jfr.DataAmount;
import jdk.jfr.Description;
import jdk.jfr.Event;
import jdk.jfr.Label;
import jdk.jfr.Name;
import jdk.jfr.StackTrace;
import jdk.jfr.Timespan;

/**
 * JDK Flight Recorder events of playback. They cost nothing while no
 * recording runs and show next to GC and thread data in JDK Mission
 * Control. Durations are given as fields, because the work is measured
 * where it happens, which is not always the thread that commits.
 */
final class PlaybackEvents {

    private static final String CATEGORY = "Replay Framework";

    private PlaybackEvents() {
    }

    /** A segment reached memory. */
    @Name("dev.voldechse.replay.SegmentLoad")
    @Label("Segment Load")
    @Category({CATEGORY, "Playback"})
    @Description("A replay segment was found or fetched, decoded and added to a session's buffer")
    @StackTrace(false)
    static final class SegmentLoad extends Event {
        @Label("Session")
        String session;
        @Label("Track")
        int track;
        @Label("Segment")
        int ordinal;
        @Label("Fetched")
        @Description("Fetched from storage rather than found in the disk cache")
        boolean fetched;
        @Label("Cache")
        @Timespan(Timespan.NANOSECONDS)
        long cacheNanos;
        @Label("Decode")
        @Timespan(Timespan.NANOSECONDS)
        long decodeNanos;
        @Label("Insert")
        @Timespan(Timespan.NANOSECONDS)
        long insertNanos;
        @Label("Frames")
        int frames;
        @Label("Stored Size")
        @DataAmount
        long storedBytes;
        @Label("Reload After Eviction")
        boolean reload;
    }

    /** A buffering episode ended. */
    @Name("dev.voldechse.replay.Buffering")
    @Label("Buffering")
    @Category({CATEGORY, "Playback"})
    @Description("A playback session waited for replay data or for the viewer's connection")
    @StackTrace(false)
    static final class Buffering extends Event {
        @Label("Session")
        String session;
        @Label("Stall")
        @Description("The episode interrupted playing, rather than following a seek or the start")
        boolean stall;
        @Label("Cause")
        @Description("What interrupted playing: DATA or VIEWER; nothing after a seek or the start")
        String cause;
        @Label("Length")
        @Timespan(Timespan.NANOSECONDS)
        long lengthNanos;
    }

    /** A segment was dropped from a session's memory. */
    @Name("dev.voldechse.replay.Eviction")
    @Label("Segment Eviction")
    @Category({CATEGORY, "Playback"})
    @StackTrace(false)
    static final class Eviction extends Event {
        @Label("Session")
        String session;
        @Label("Track")
        int track;
        @Label("Segment")
        int ordinal;
    }

    /** A query for the frames due took at least {@link #THRESHOLD_NANOS}. */
    @Name("dev.voldechse.replay.FrameQuery")
    @Label("Slow Frame Query")
    @Category({CATEGORY, "Playback"})
    @Description("The scheduler's query for the frames due took 5 ms or more")
    @StackTrace(false)
    static final class FrameQuery extends Event {
        static final long THRESHOLD_NANOS = 5_000_000L;

        @Label("Session")
        String session;
        @Label("Frames")
        int frames;
        @Label("Query")
        @Timespan(Timespan.NANOSECONDS)
        long queryNanos;
    }
}
