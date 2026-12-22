package dev.voldechse.replayframework.adapter.paper.argus.value;

import java.util.Map;
import java.util.Objects;

/**
 * The world clocks, which carry the time of day. A client counts them on by
 * itself, so they are written once per second of game time, and at once when a
 * clock does something else than running on: a command set it, or its rate
 * changed.
 *
 * @param <K> how a version identifies a clock
 */
public abstract class ClockValue<K> implements WatchValue<ClockValue.Reading<K>> {

    /** The server synchronizes the game time once per second. */
    private static final long INTERVAL_TICKS = 20L;

    /**
     * @param gameTime the game time of the reading
     * @param clocks every world clock
     */
    public record Reading<K>(long gameTime, Map<K, Clock> clocks) {
        public Reading {
            clocks = Map.copyOf(Objects.requireNonNull(clocks, "clocks"));
        }
    }

    /**
     * @param rate ticks the clock advances per game tick; zero while it stands
     */
    public record Clock(long totalTicks, float partialTick, float rate) {
    }

    @Override
    public final String key() {
        return "time";
    }

    @Override
    public final boolean changed(Reading<K> sent, Reading<K> current) {
        long elapsed = current.gameTime() - sent.gameTime();
        if (elapsed < 0L || elapsed >= INTERVAL_TICKS) {
            return true;
        }
        if (!sent.clocks().keySet().equals(current.clocks().keySet())) {
            return true;
        }
        for (Map.Entry<K, Clock> entry : current.clocks().entrySet()) {
            Clock before = sent.clocks().get(entry.getKey());
            Clock now = entry.getValue();
            if (before.rate() != now.rate()) {
                return true;
            }
            double expected = before.totalTicks() + before.partialTick() + elapsed * (double) before.rate();
            if (Math.abs(now.totalTicks() + now.partialTick() - expected) >= 1.0D) {
                return true;
            }
        }
        return false;
    }
}
