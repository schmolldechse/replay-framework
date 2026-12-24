package dev.voldechse.replayframework.api.recording;

import java.time.Duration;
import java.util.Objects;

/**
 * Immutable options that control recording behavior independently from size
 * and resource budgets.
 */
public final class RecordingOptions {
    private static final Duration DEFAULT_CHECKPOINT_INTERVAL = Duration.ofSeconds(30);
    private static final RecordingOptions DEFAULT =
            new RecordingOptions(
                    DEFAULT_CHECKPOINT_INTERVAL, ObserverOptions.defaults(), ScoreboardSource.mainBoard());

    private final Duration checkpointInterval;
    private final ObserverOptions observers;
    private final ScoreboardSource scoreboard;

    private RecordingOptions(
            Duration checkpointInterval, ObserverOptions observers, ScoreboardSource scoreboard) {
        this.checkpointInterval = checkpointInterval;
        this.observers = observers;
        this.scoreboard = scoreboard;
    }

    /** {@return a builder initialized with the framework defaults} */
    public static Builder builder() {
        return new Builder();
    }

    /** {@return the interval between regular checkpoints} */
    public Duration checkpointInterval() {
        return checkpointInterval;
    }

    /** {@return how the recording's virtual observers behave} */
    public ObserverOptions observers() {
        return observers;
    }

    /**
     * The scoreboard whose sidebar, display objectives and teams belong to the scene.
     *
     * @return the source
     * @since 1.0
     */
    public ScoreboardSource scoreboard() {
        return scoreboard;
    }

    /** {@return the immutable default option snapshot} */
    public static RecordingOptions defaults() {
        return DEFAULT;
    }

    /** Builder for an immutable recording option snapshot. */
    public static final class Builder {
        private Duration checkpointInterval = DEFAULT_CHECKPOINT_INTERVAL;
        private ObserverOptions observers = ObserverOptions.defaults();
        private ScoreboardSource scoreboard = ScoreboardSource.mainBoard();

        private Builder() {
        }

        /**
         * Sets the checkpoint interval.
         *
         * @param interval positive and at most what nanoseconds in a {@code long} can hold
         * @return this builder
         */
        public Builder checkpointInterval(Duration interval) {
            this.checkpointInterval = Objects.requireNonNull(interval, "checkpointInterval");
            return this;
        }

        /**
         * Sets how the recording's virtual observers behave.
         *
         * @param observers their options
         * @return this builder
         */
        public Builder observers(ObserverOptions observers) {
            this.observers = Objects.requireNonNull(observers, "observers");
            return this;
        }

        /**
         * Sets the scoreboard of the scene.
         *
         * @param scoreboard the source
         * @return this builder
         * @since 1.0
         */
        public Builder scoreboard(ScoreboardSource scoreboard) {
            this.scoreboard = Objects.requireNonNull(scoreboard, "scoreboard");
            return this;
        }

        /**
         * Validates and creates an immutable option snapshot.
         *
         * @return the options
         */
        public RecordingOptions build() {
            Duration interval = Objects.requireNonNull(checkpointInterval, "checkpointInterval");
            if (interval.isZero() || interval.isNegative()) {
                throw new IllegalArgumentException("checkpointInterval must be positive");
            }
            try {
                if (interval.toNanos() <= 0L) {
                    throw new IllegalArgumentException("checkpointInterval must be positive");
                }
            } catch (ArithmeticException overflow) {
                throw new IllegalArgumentException(
                        "checkpointInterval must be representable in nanoseconds", overflow);
            }
            return new RecordingOptions(interval, observers, scoreboard);
        }
    }
}
