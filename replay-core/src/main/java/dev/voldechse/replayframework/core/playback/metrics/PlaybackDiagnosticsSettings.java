package dev.voldechse.replayframework.core.playback.metrics;

import java.time.Duration;
import java.util.Objects;

/**
 * Thresholds of the stall monitor and the summary on session close.
 *
 * @param stallThreshold a stall longer than this is reported
 * @param slowLoadThreshold a segment load longer than this is reported
 * @param reloadWindow a segment loaded again within this time after its eviction is reported
 * @param logAlerts whether a threshold that is crossed is logged as a warning; the event is raised either way
 * @param logOnClose whether a one-line summary is logged when a session closes
 */
public record PlaybackDiagnosticsSettings(
        Duration stallThreshold,
        Duration slowLoadThreshold,
        Duration reloadWindow,
        boolean logAlerts,
        boolean logOnClose) {

    /** The defaults: 1 s stalls, 250 ms loads, 5 s reloads, nothing logged. */
    public static final PlaybackDiagnosticsSettings DEFAULTS = new PlaybackDiagnosticsSettings(
            Duration.ofSeconds(1), Duration.ofMillis(250), Duration.ofSeconds(5), false, false);

    /** Validates that every threshold is positive. */
    public PlaybackDiagnosticsSettings {
        requirePositive(stallThreshold, "stallThreshold");
        requirePositive(slowLoadThreshold, "slowLoadThreshold");
        requirePositive(reloadWindow, "reloadWindow");
    }

    private static void requirePositive(Duration value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isNegative() || value.isZero()) {
            throw new IllegalArgumentException(name + " must be positive");
        }
    }
}
