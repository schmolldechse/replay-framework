package dev.voldechse.replayframework.core.inspect.remote;

import java.time.Duration;
import java.util.Objects;

/**
 * When a session that nobody uses ends.
 *
 * @param connectTimeout how long a new session waits for the first browser
 * @param reconnectGrace how long it waits after the last browser left
 * @param idleTimeout how long connected browsers may ask for nothing
 */
public record LifetimePolicy(Duration connectTimeout, Duration reconnectGrace, Duration idleTimeout) {

    /** Requires positive durations. */
    public LifetimePolicy {
        for (Duration duration : new Duration[] {connectTimeout, reconnectGrace, idleTimeout}) {
            Objects.requireNonNull(duration, "duration");
            if (!duration.isPositive()) {
                throw new IllegalArgumentException("the timeouts of a session must be positive");
            }
        }
    }

    /**
     * One minute to connect and to come back, and a configured idle timeout.
     *
     * @param idleTimeout how long connected browsers may ask for nothing
     * @return the policy
     */
    public static LifetimePolicy withIdleTimeout(Duration idleTimeout) {
        return new LifetimePolicy(Duration.ofMinutes(1), Duration.ofMinutes(1), idleTimeout);
    }
}
