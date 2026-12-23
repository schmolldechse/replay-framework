package dev.voldechse.replayframework.api.playback;

import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.ReplayDefaults;
import java.util.Objects;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.bukkit.entity.Player;

/** Immutable request to open one replay for one Paper viewer. */
public final class PlaybackRequest {
    private final ReplayId replayId;
    private final Player viewer;
    private final PlaybackBufferOptions bufferOptions;
    private final Optional<ObserverPlacement> observerPlacement;

    private PlaybackRequest(Builder builder) {
        this.replayId = Objects.requireNonNull(builder.replayId, "replayId");
        this.viewer = Objects.requireNonNull(builder.viewer, "viewer");
        this.bufferOptions = builder.bufferOptions;
        this.observerPlacement = builder.observerPlacement;
    }

    /** {@return the replay to open} */
    public ReplayId replayId() {
        return replayId;
    }

    /** {@return the Paper viewer} */
    public Player viewer() {
        return viewer;
    }

    /** {@return the session-local buffering options} */
    public PlaybackBufferOptions bufferOptions() {
        return bufferOptions;
    }

    /** {@return the exact or replay-derived initial placement, if one was chosen} */
    public Optional<ObserverPlacement> observerPlacement() {
        return observerPlacement;
    }

    /**
     * Creates a request builder with the buffer options of the server.
     *
     * @param defaults {@link dev.voldechse.replayframework.api.ReplayFramework#defaults()}
     * @return request builder
     * @since 1.0
     */
    public static Builder builder(ReplayDefaults defaults) {
        return new Builder(Objects.requireNonNull(defaults, "defaults").playbackBufferOptions());
    }

    /** Builder for an immutable playback request. */
    public static final class Builder {
        private @Nullable ReplayId replayId;
        private @Nullable Player viewer;
        private PlaybackBufferOptions bufferOptions;
        private Optional<ObserverPlacement> observerPlacement = Optional.empty();

        private Builder(PlaybackBufferOptions bufferOptions) {
            this.bufferOptions = bufferOptions;
        }

        /**
         * Sets the replay to open.
         *
         * @param replayId replay identifier
         * @return this builder
         */
        public Builder replay(ReplayId replayId) {
            this.replayId = Objects.requireNonNull(replayId, "replayId");
            return this;
        }

        /**
         * Sets the Paper viewer. Online and world checks are performed by the
         * asynchronous playback service, not by this builder.
         *
         * @param viewer Paper viewer
         * @return this builder
         */
        public Builder viewer(Player viewer) {
            this.viewer = Objects.requireNonNull(viewer, "viewer");
            return this;
        }

        /**
         * Sets session-local buffering options.
         *
         * @param bufferOptions buffer options
         * @return this builder
         */
        public Builder buffer(PlaybackBufferOptions bufferOptions) {
            this.bufferOptions = Objects.requireNonNull(bufferOptions, "bufferOptions");
            return this;
        }

        /**
         * Selects an exact or replay-derived observer placement.
         *
         * @param observerPlacement where the viewer is placed
         * @return this builder
         */
        public Builder observerPlacement(ObserverPlacement observerPlacement) {
            this.observerPlacement = Optional.of(
                    Objects.requireNonNull(observerPlacement, "observerPlacement"));
            return this;
        }

        /**
         * Builds the immutable request.
         *
         * @return playback request
         */
        public PlaybackRequest build() {
            return new PlaybackRequest(this);
        }
    }
}
