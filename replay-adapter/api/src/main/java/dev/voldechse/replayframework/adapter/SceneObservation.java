package dev.voldechse.replayframework.adapter;

import dev.voldechse.replayframework.api.recording.ScoreboardSource;
import dev.voldechse.replayframework.api.recording.ObserverOptions;
import dev.voldechse.replayframework.api.recording.RecordingScope;
import dev.voldechse.replayframework.format.track.TrackSubject;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/**
 * Adapter boundary for observing a recording scope independently of the
 * players that happen to be connected.
 *
 * <p>An adapter places virtual observers for a scope and
 * publishes what they see through its {@link CaptureBridge} with the identity
 * of the watch in {@link CaptureContext#observation()}. The core only
 * opens and closes a watch per recording; it never sees an observer.</p>
 *
 * <p>The watch is the only boundary of a recording: everything its observers
 * see belongs to it, and the adapter publishes every other packet once for
 * each watch that covers it.</p>
 */
public interface SceneObservation {

    /**
     * Starts observing a scope. May be called from any thread.
     *
     * @throws IllegalArgumentException when the scope exceeds a budget
     */
    Watch watch(Request request);

    /**
     * One recording's request for observers.
     *
     * @param observationId identity every packet of the watch carries in
     *                      {@link CaptureContext#observation()}
     * @param scope what the recording covers
     * @param participants players the recording follows; empty follows all
     *                     players in the scope
     * @param options grace period and budgets of the observers
     * @param scoreboard the scoreboard of the scene
     */
    record Request(
            UUID observationId,
            RecordingScope scope,
            Set<UUID> participants,
            ObserverOptions options,
            ScoreboardSource scoreboard) {

        /** A request that records the main scoreboard. */
        public Request(UUID observationId, RecordingScope scope, Set<UUID> participants, ObserverOptions options) {
            this(observationId, scope, participants, options, ScoreboardSource.mainBoard());
        }

        public Request {
            Objects.requireNonNull(scoreboard, "scoreboard");
            Objects.requireNonNull(observationId, "observationId");
            Objects.requireNonNull(scope, "scope");
            participants = Set.copyOf(Objects.requireNonNull(participants, "participants"));
            Objects.requireNonNull(options, "options");
        }
    }

    /** One recording's claim on its observers; closing is idempotent. */
    interface Watch extends AutoCloseable {

        /**
         * Returns what the observers see right now: the chunks of every
         * open observer. Checkpoints of the recording cover it, so a seek
         * restores a scene the following stream fits. May be called from any
         * thread.
         */
        RecordingScope coverage();

        /**
         * Returns the subjects whose state the recording keeps right now:
         * the players and entities inside what the observers see. A subject
         * is in it from its presence event until its leaving event. May be
         * called from any thread.
         */
        Set<TrackSubject> subjects();

        /**
         * Completes after the watch observed its first server tick, when its
         * observers and subjects are populated. The first checkpoint waits
         * for this so the recording starts with the subjects the watch
         * actually keeps. May be called from any thread.
         *
         * @return stage completed when the watch is ready, or failed when it
         *         closed before its first tick
         */
        default CompletionStage<Void> ready() {
            return CompletableFuture.completedFuture(null);
        }

        @Override
        void close();
    }
}
