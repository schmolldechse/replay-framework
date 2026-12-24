package dev.voldechse.replayframework.api.recording;

import java.time.Duration;
import java.util.Objects;
import java.util.OptionalInt;

/**
 * How the virtual observers of a recording behave.
 *
 * <p>Virtual observers receive the scene on the recording's behalf. Fixed
 * observers cover the bounded regions of a scope. Companion observers follow
 * players through whole worlds and stay where a player left, died or logged
 * out. No budget is limited by default.</p>
 */
public final class ObserverOptions {

    private static final Duration DEFAULT_GRACE_PERIOD = Duration.ofSeconds(30);
    private static final int DEFAULT_MAX_VIEW_DISTANCE = 8;
    private static final ObserverOptions DEFAULT = builder().build();

    private final Duration gracePeriod;
    private final OptionalInt maxEyesPerRegion;
    private final OptionalInt maxCompanions;
    private final int maxViewDistance;

    private ObserverOptions(Builder builder) {
        this.gracePeriod = builder.gracePeriod;
        this.maxEyesPerRegion = builder.maxEyesPerRegion;
        this.maxCompanions = builder.maxCompanions;
        this.maxViewDistance = builder.maxViewDistance;
    }

    /** {@return a builder that starts from the defaults} */
    public static Builder builder() {
        return new Builder();
    }

    /** {@return the defaults: 30 seconds grace, no budget, view distance 8} */
    public static ObserverOptions defaults() {
        return DEFAULT;
    }

    /**
     * {@return how long a companion keeps observing after its player logged out or
     * left the recorded worlds} Zero closes it at once.
     */
    public Duration gracePeriod() {
        return gracePeriod;
    }

    /** {@return the most fixed observers one region may use, empty means unlimited} */
    public OptionalInt maxEyesPerRegion() {
        return maxEyesPerRegion;
    }

    /** {@return the most players followed at once, empty means unlimited} */
    public OptionalInt maxCompanions() {
        return maxCompanions;
    }

    /**
     * {@return the largest chunk radius one fixed observer loads} A larger radius
     * means fewer observers for a region and more chunks around it.
     */
    public int maxViewDistance() {
        return maxViewDistance;
    }

    /** Builder for an immutable observer option snapshot. */
    public static final class Builder {
        private Duration gracePeriod = DEFAULT_GRACE_PERIOD;
        private OptionalInt maxEyesPerRegion = OptionalInt.empty();
        private OptionalInt maxCompanions = OptionalInt.empty();
        private int maxViewDistance = DEFAULT_MAX_VIEW_DISTANCE;

        private Builder() {
        }

        /**
         * Sets the grace period after a followed player is gone.
         *
         * @param gracePeriod how long the companion stays, not negative
         * @return this builder
         */
        public Builder gracePeriod(Duration gracePeriod) {
            Objects.requireNonNull(gracePeriod, "gracePeriod");
            if (gracePeriod.isNegative()) {
                throw new IllegalArgumentException("gracePeriod must not be negative");
            }
            this.gracePeriod = gracePeriod;
            return this;
        }

        /**
         * Limits the fixed observers of one region. The recording fails to start above it.
         *
         * @param maxEyes the limit, at least 1
         * @return this builder
         */
        public Builder maxEyesPerRegion(int maxEyes) {
            if (maxEyes < 1) {
                throw new IllegalArgumentException("maxEyesPerRegion must be positive");
            }
            this.maxEyesPerRegion = OptionalInt.of(maxEyes);
            return this;
        }

        /**
         * Removes the limit of fixed observers per region.
         *
         * @return this builder
         */
        public Builder unlimitedEyesPerRegion() {
            this.maxEyesPerRegion = OptionalInt.empty();
            return this;
        }

        /**
         * Limits the players followed at once. Further players are not followed.
         *
         * @param maxCompanions the limit, 0 follows nobody
         * @return this builder
         */
        public Builder maxCompanions(int maxCompanions) {
            if (maxCompanions < 0) {
                throw new IllegalArgumentException("maxCompanions must not be negative");
            }
            this.maxCompanions = OptionalInt.of(maxCompanions);
            return this;
        }

        /**
         * Removes the limit of followed players.
         *
         * @return this builder
         */
        public Builder unlimitedCompanions() {
            this.maxCompanions = OptionalInt.empty();
            return this;
        }

        /**
         * Sets the largest chunk radius of one fixed observer.
         *
         * @param maxViewDistance the radius in chunks, from 3 to 32
         * @return this builder
         */
        public Builder maxViewDistance(int maxViewDistance) {
            if (maxViewDistance < 3 || maxViewDistance > 32) {
                throw new IllegalArgumentException("maxViewDistance must be between 3 and 32");
            }
            this.maxViewDistance = maxViewDistance;
            return this;
        }

        /** {@return the options} */
        public ObserverOptions build() {
            return new ObserverOptions(this);
        }
    }
}
