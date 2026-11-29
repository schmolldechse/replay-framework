package dev.voldechse.replayframework.core.playback.metrics;

import dev.voldechse.replayframework.api.playback.PlaybackMetrics;
import java.time.Duration;
import java.util.Arrays;

/**
 * Measurements of the last minute, for distributions over the last 10
 * seconds and the last minute.
 *
 * <p>A ring of {@value #CAPACITY} samples; when more arrive within a
 * minute, the oldest drop out first, so the windows stay correct for the
 * recent past. Adding is constant time; a distribution is computed only
 * when asked for. Thread-safe.</p>
 */
final class RollingWindow {

    static final int CAPACITY = 1 << 16;
    static final long TEN_SECONDS = Duration.ofSeconds(10).toNanos();
    static final long MINUTE = Duration.ofMinutes(1).toNanos();

    private final long[] times = new long[CAPACITY];
    private final long[] values = new long[CAPACITY];
    private long written;
    private long total;

    synchronized void add(long nowNanos, long value) {
        int slot = (int) (written & (CAPACITY - 1));
        times[slot] = nowNanos;
        values[slot] = value;
        written++;
        total++;
    }

    /** Measurements since the window was created. */
    synchronized long total() {
        return total;
    }

    /** Sum of the values within the span before now. */
    synchronized long sum(long nowNanos, long spanNanos) {
        long sum = 0L;
        for (long index = written - 1; index >= 0 && index >= written - CAPACITY; index--) {
            int slot = (int) (index & (CAPACITY - 1));
            if (times[slot] < nowNanos - spanNanos) {
                break;
            }
            sum += values[slot];
        }
        return sum;
    }

    /** Distribution of the values within the span before now. */
    PlaybackMetrics.Window window(long nowNanos, long spanNanos) {
        long[] recent;
        synchronized (this) {
            int available = (int) Math.min(written, CAPACITY);
            recent = new long[available];
            int count = 0;
            for (long index = written - 1; index >= written - available; index--) {
                int slot = (int) (index & (CAPACITY - 1));
                if (times[slot] < nowNanos - spanNanos) {
                    break;
                }
                recent[count++] = values[slot];
            }
            recent = Arrays.copyOf(recent, count);
        }
        if (recent.length == 0) {
            return PlaybackMetrics.Window.EMPTY;
        }
        Arrays.sort(recent);
        return new PlaybackMetrics.Window(
                recent.length,
                Duration.ofNanos(recent[0]),
                Duration.ofNanos(percentile(recent, 0.5)),
                Duration.ofNanos(percentile(recent, 0.95)),
                Duration.ofNanos(recent[recent.length - 1]));
    }

    /** The timing over the last 10 seconds and the last minute. */
    PlaybackMetrics.Timing timing(long nowNanos) {
        return new PlaybackMetrics.Timing(total(), window(nowNanos, TEN_SECONDS), window(nowNanos, MINUTE));
    }

    private static long percentile(long[] sorted, double quantile) {
        int index = (int) Math.ceil(quantile * sorted.length) - 1;
        return sorted[Math.max(0, Math.min(sorted.length - 1, index))];
    }
}
