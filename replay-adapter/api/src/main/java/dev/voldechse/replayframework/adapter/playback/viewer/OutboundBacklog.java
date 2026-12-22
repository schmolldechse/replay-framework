package dev.voldechse.replayframework.adapter.playback.viewer;

import java.time.Duration;
import java.util.Objects;

/**
 * What waits for the viewer's connection: work the connection has not
 * accepted yet because it is not writable.
 *
 * @param operations queued operations
 * @param oldestWait how long the oldest of them has waited; zero when none waits
 */
public record OutboundBacklog(int operations, Duration oldestWait) {

    /** Nothing waits. */
    public static final OutboundBacklog EMPTY = new OutboundBacklog(0, Duration.ZERO);

    /** Validates the backlog. */
    public OutboundBacklog {
        if (operations < 0) {
            throw new IllegalArgumentException("operations must not be negative");
        }
        Objects.requireNonNull(oldestWait, "oldestWait");
        if (oldestWait.isNegative()) {
            throw new IllegalArgumentException("oldestWait must not be negative");
        }
        if (operations == 0 && !oldestWait.isZero()) {
            throw new IllegalArgumentException("an empty backlog has no wait");
        }
    }
}
