package dev.voldechse.replayframework.core.playback.timeline;

import dev.voldechse.replayframework.api.playback.PlaybackSnapshot;
import dev.voldechse.replayframework.api.playback.PlaybackStatus;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.Supplier;

/** What a playback does. It is in exactly one of these at a time. */
sealed interface PlaybackState {

    /** How the state is called outside. */
    PlaybackStatus status();

    /**
     * Nothing was shown yet.
     *
     * @param play whether it plays once it was prepared
     */
    record Opening(boolean play) implements PlaybackState {
        @Override
        public PlaybackStatus status() {
            return PlaybackStatus.PREPARING;
        }
    }

    /**
     * The scene is brought to another position.
     *
     * @param seek the seek that asked for it
     * @param step how far it is
     * @param play whether the replay plays afterwards
     */
    record Seeking(Seek seek, Step step, boolean play) implements PlaybackState {
        @Override
        public PlaybackStatus status() {
            return PlaybackStatus.BUFFERING;
        }

        Seeking at(Step next) {
            return new Seeking(seek, next, play);
        }
    }

    /** The steps of a seek, in order. */
    enum Step {
        /** The viewer takes what was sent before. */
        DRAINING,
        /** The viewer is on its way into another world. */
        MOVING,
        /** The scene is read. */
        READING,
        /** The viewer takes the new scene. */
        DELIVERING
    }

    /** The replay plays. */
    record Playing() implements PlaybackState {
        @Override
        public PlaybackStatus status() {
            return PlaybackStatus.PLAYING;
        }
    }

    /** The replay would play, but waits for data or for the viewer's connection. */
    record Stalled() implements PlaybackState {
        @Override
        public PlaybackStatus status() {
            return PlaybackStatus.BUFFERING;
        }
    }

    /** The scene stands. */
    record Paused() implements PlaybackState {
        @Override
        public PlaybackStatus status() {
            return PlaybackStatus.PAUSED;
        }
    }

    /** The scene stands at the end of the replay. */
    record Ended() implements PlaybackState {
        @Override
        public PlaybackStatus status() {
            return PlaybackStatus.ENDED;
        }
    }

    /**
     * The playback is over.
     *
     * @param status whether it was closed or failed
     */
    record Over(PlaybackStatus status) implements PlaybackState {
    }

    /** One seek, from its request to its answer. */
    final class Seek {
        final long targetNanos;
        /** The requested position. Empty if the seek was not started with a position. */
        final Optional<Duration> requested;
        final Optional<WorldChange> worldChange;
        /** Whether the viewer's client showed exactly the scene when the seek began. */
        final boolean intact;
        final CompletableFuture<PlaybackSnapshot> answer;
        /** Why the viewer did not get into the other world. It was then shown the old one. */
        Throwable notMoved;

        Seek(
                long targetNanos,
                Optional<Duration> requested,
                Optional<WorldChange> worldChange,
                boolean intact,
                CompletableFuture<PlaybackSnapshot> answer) {
            this.targetNanos = targetNanos;
            this.requested = requested;
            this.worldChange = worldChange;
            this.intact = intact;
            this.answer = answer;
        }
    }

    /**
     * The viewer changes the recorded world it watches.
     *
     * @param world the recorded world to show
     * @param move moves the viewer
     * @param select checks the viewer's world and plays the tracks of the new one
     */
    record WorldChange(String world, Supplier<CompletionStage<Void>> move, Runnable select) {
    }
}
