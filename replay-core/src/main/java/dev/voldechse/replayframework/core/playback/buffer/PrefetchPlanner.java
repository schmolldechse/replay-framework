package dev.voldechse.replayframework.core.playback.buffer;

import dev.voldechse.replayframework.api.playback.PlaybackBufferOptions;
import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.core.playback.cache.SegmentCache.SegmentRef;
import java.util.ArrayList;
import java.util.List;

/** Chooses which segments a playback wants in memory, and in which order. */
final class PrefetchPlanner {

    private PrefetchPlanner() {
    }

    /**
     * The segment that is played, or the last one before quiet time, and those
     * that follow within the preload window, as far as the disk budget allows.
     *
     * @param positionNanos the playback position
     * @param speed the speed, which stretches the window
     * @param segments the segments of the track in order of time
     * @param options the buffer options of the session
     * @return the segments, the most urgent first
     */
    static List<SegmentRef> plan(
            long positionNanos, PlaybackSpeed speed, List<SegmentRef> segments, PlaybackBufferOptions options) {
        long endNanos = saturatingAdd(positionNanos, preloadNanos(options, speed));
        List<SegmentRef> planned = new ArrayList<>();
        long budget = options.diskBudgetBytes();
        for (int index = 0; index < segments.size(); index++) {
            SegmentRef segment = segments.get(index);
            if (segment.endNanos() < positionNanos
                    && index + 1 < segments.size() && segments.get(index + 1).startNanos() <= positionNanos) {
                continue;
            }
            // The first is needed whatever it costs.
            if (!planned.isEmpty()
                    && (segment.startNanos() > endNanos || segment.artifact().sizeBytes() > budget)) {
                break;
            }
            budget -= Math.min(budget, segment.artifact().sizeBytes());
            planned.add(segment);
        }
        return planned;
    }

    /** How far ahead a playback loads: replay time runs faster at a higher speed. */
    static long preloadNanos(PlaybackBufferOptions options, PlaybackSpeed speed) {
        long nanos = options.preloadAhead().toNanos();
        return switch (speed) {
            case QUARTER -> Math.ceilDiv(nanos, 4L);
            case HALF -> Math.ceilDiv(nanos, 2L);
            case NORMAL -> nanos;
            case DOUBLE -> saturatingMultiply(nanos, 2L);
            case QUADRUPLE -> saturatingMultiply(nanos, 4L);
        };
    }

    static long saturatingAdd(long left, long right) {
        return left > Long.MAX_VALUE - right ? Long.MAX_VALUE : left + right;
    }

    private static long saturatingMultiply(long left, long right) {
        return left > Long.MAX_VALUE / right ? Long.MAX_VALUE : left * right;
    }
}
