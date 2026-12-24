package dev.voldechse.replayframework.core.playback.metrics;

/**
 * Counts per second over the last minute, for rates. Unlike a
 * {@link RollingWindow}, it keeps no sample per event, so a rate stays
 * correct however many events arrive. Thread-safe.
 */
final class SecondCounter {

    private static final long SECOND = 1_000_000_000L;
    private static final int SLOTS = 60;

    private final long[] seconds = new long[SLOTS];
    private final long[] counts = new long[SLOTS];

    SecondCounter() {
        java.util.Arrays.fill(seconds, Long.MIN_VALUE);
    }

    synchronized void add(long nowNanos, long count) {
        long second = Math.floorDiv(nowNanos, SECOND);
        int slot = (int) Math.floorMod(second, SLOTS);
        if (seconds[slot] != second) {
            seconds[slot] = second;
            counts[slot] = 0L;
        }
        counts[slot] += count;
    }

    /**
     * Counts per second over the last full seconds before the current one,
     * so a second that just began does not lower the rate.
     */
    synchronized double perSecond(long nowNanos, int window) {
        long current = Math.floorDiv(nowNanos, SECOND);
        long total = 0L;
        for (int slot = 0; slot < SLOTS; slot++) {
            long age = current - seconds[slot];
            if (age >= 1 && age <= window) {
                total += counts[slot];
            }
        }
        return total / (double) window;
    }
}
