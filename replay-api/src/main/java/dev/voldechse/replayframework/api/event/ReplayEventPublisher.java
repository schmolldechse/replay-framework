package dev.voldechse.replayframework.api.event;

import dev.voldechse.replayframework.api.failure.ReplayFailureCode;
import dev.voldechse.replayframework.api.id.PlaybackSessionId;
import dev.voldechse.replayframework.api.id.RecordingSessionId;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.playback.PlaybackEndReason;
import dev.voldechse.replayframework.api.playback.PlaybackSnapshot;
import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.api.playback.PlaybackStatus;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.api.recording.ReplayCompletionReason;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import org.bukkit.plugin.Plugin;

/**
 * Read-only publisher for framework lifecycle events.
 *
 * <p>Events are transient notifications, not a durable journal. The public
 * contract intentionally exposes no publish method.</p>
 */
public interface ReplayEventPublisher {
    /**
     * Subscribes a listener to future events. The subscription ends when its
     * plugin has finished disabling.
     *
     * <p>A listener receives one event after the other, in the order they
     * were published, and off the Paper server thread. Its failures change
     * nothing for the framework and for other listeners. The exception are
     * playback completions whose reason is
     * {@linkplain PlaybackEndReason#deliveredSynchronously() delivered
     * synchronously}: those run on the server thread and do not wait for the
     * events before them.</p>
     *
     * @param owner the plugin the listener belongs to
     * @param listener event listener
     * @return idempotent subscription handle
     * @throws IllegalStateException when the plugin is not enabled
     */
    Subscription subscribe(Plugin owner, Consumer<? super ReplayEvent> listener);

    /** Common immutable event contract. */
    sealed interface ReplayEvent
            permits ReplayDeleted,
                    RecordingStatusChanged,
                    PlaybackStatusChanged,
                    PlaybackSpeedChanged,
                    PlaybackSeeked,
                    PlaybackBufferChanged,
                    RecordingCompleted,
                    PlaybackOpened,
                    PlaybackCompleted,
                    PlaybackEntityInteracted,
                    PlaybackBlockInteracted,
                    PlaybackDiagnostic {
        /**
         * Returns the event creation instant.
         *
         * @return event timestamp
         */
        Instant occurredAt();
    }

    /**
     * A replay is gone: its files, its catalog entry and its metadata. Raised
     * once, on the server that finished the deletion, so that an integration
     * can forget what it keeps about the replay.
     *
     * @param replayId replay identifier
     * @param occurredAt event timestamp
     * @since 1.0
     */
    record ReplayDeleted(ReplayId replayId, Instant occurredAt) implements ReplayEvent {
        /** Validates the event. */
        public ReplayDeleted {
            Objects.requireNonNull(replayId, "replayId");
            Objects.requireNonNull(occurredAt, "occurredAt");
        }
    }

    /**
     * Event for one recording status transition.
     *
     * @param sessionId recording session identifier
     * @param replayId replay identifier
     * @param previous previous status
     * @param current current status
     * @param occurredAt event timestamp
     */
    record RecordingStatusChanged(
            RecordingSessionId sessionId,
            ReplayId replayId,
            RecordingStatus previous,
            RecordingStatus current,
            Instant occurredAt) implements ReplayEvent {
        /** Validates that this event represents an actual status transition. */
        public RecordingStatusChanged {
            Objects.requireNonNull(sessionId, "sessionId");
            Objects.requireNonNull(replayId, "replayId");
            Objects.requireNonNull(previous, "previous");
            Objects.requireNonNull(current, "current");
            Objects.requireNonNull(occurredAt, "occurredAt");
            if (previous == current) {
                throw new IllegalArgumentException("previous and current status must differ");
            }
        }
    }

    /**
     * Event for one playback status transition.
     *
     * @param sessionId playback session identifier
     * @param replayId replay identifier
     * @param viewerId viewer UUID
     * @param previous previous status
     * @param current current status
     * @param snapshot resulting playback snapshot
     * @param occurredAt event timestamp
     */
    record PlaybackStatusChanged(
            PlaybackSessionId sessionId,
            ReplayId replayId,
            UUID viewerId,
            PlaybackStatus previous,
            PlaybackStatus current,
            PlaybackSnapshot snapshot,
            Instant occurredAt) implements ReplayEvent {
        /** Validates transition identity and snapshot consistency. */
        public PlaybackStatusChanged {
            Objects.requireNonNull(sessionId, "sessionId");
            Objects.requireNonNull(replayId, "replayId");
            Objects.requireNonNull(viewerId, "viewerId");
            Objects.requireNonNull(previous, "previous");
            Objects.requireNonNull(current, "current");
            Objects.requireNonNull(snapshot, "snapshot");
            Objects.requireNonNull(occurredAt, "occurredAt");
            if (previous == current) {
                throw new IllegalArgumentException("previous and current status must differ");
            }
            if (snapshot.status() != current) {
                throw new IllegalArgumentException("snapshot status must match current status");
            }
        }
    }

    /**
     * Event for one session-local speed transition.
     *
     * @param sessionId playback session identifier
     * @param replayId replay identifier
     * @param viewerId viewer UUID
     * @param previous previous speed
     * @param current current speed
     * @param snapshot resulting playback snapshot
     * @param occurredAt event timestamp
     */
    record PlaybackSpeedChanged(
            PlaybackSessionId sessionId,
            ReplayId replayId,
            UUID viewerId,
            PlaybackSpeed previous,
            PlaybackSpeed current,
            PlaybackSnapshot snapshot,
            Instant occurredAt) implements ReplayEvent {
        /** Validates speed transition identity and snapshot consistency. */
        public PlaybackSpeedChanged {
            Objects.requireNonNull(sessionId, "sessionId");
            Objects.requireNonNull(replayId, "replayId");
            Objects.requireNonNull(viewerId, "viewerId");
            Objects.requireNonNull(previous, "previous");
            Objects.requireNonNull(current, "current");
            Objects.requireNonNull(snapshot, "snapshot");
            Objects.requireNonNull(occurredAt, "occurredAt");
            if (previous == current) {
                throw new IllegalArgumentException("previous and current speed must differ");
            }
            if (snapshot.speed() != current) {
                throw new IllegalArgumentException("snapshot speed must match current speed");
            }
        }
    }

    /**
     * Event for one applied seek operation.
     *
     * @param sessionId playback session identifier
     * @param replayId replay identifier
     * @param viewerId viewer UUID
     * @param requestedPosition requested position after input normalization
     * @param appliedPosition position applied by the timeline
     * @param snapshot resulting playback snapshot
     * @param occurredAt event timestamp
     */
    record PlaybackSeeked(
            PlaybackSessionId sessionId,
            ReplayId replayId,
            UUID viewerId,
            Duration requestedPosition,
            Duration appliedPosition,
            PlaybackSnapshot snapshot,
            Instant occurredAt) implements ReplayEvent {
        /** Validates nonnegative positions and snapshot consistency. */
        public PlaybackSeeked {
            Objects.requireNonNull(sessionId, "sessionId");
            Objects.requireNonNull(replayId, "replayId");
            Objects.requireNonNull(viewerId, "viewerId");
            requireNonNegative(requestedPosition, "requestedPosition");
            requireNonNegative(appliedPosition, "appliedPosition");
            Objects.requireNonNull(snapshot, "snapshot");
            Objects.requireNonNull(occurredAt, "occurredAt");
            if (!snapshot.position().equals(appliedPosition)) {
                throw new IllegalArgumentException(
                        "snapshot position must match applied position");
            }
        }
    }

    /**
     * Event for a changed available buffer window.
     *
     * @param sessionId playback session identifier
     * @param replayId replay identifier
     * @param viewerId viewer UUID
     * @param snapshot resulting playback snapshot
     * @param occurredAt event timestamp
     */
    record PlaybackBufferChanged(
            PlaybackSessionId sessionId,
            ReplayId replayId,
            UUID viewerId,
            PlaybackSnapshot snapshot,
            Instant occurredAt) implements ReplayEvent {
        /** Validates event identity and snapshot. */
        public PlaybackBufferChanged {
            Objects.requireNonNull(sessionId, "sessionId");
            Objects.requireNonNull(replayId, "replayId");
            Objects.requireNonNull(viewerId, "viewerId");
            Objects.requireNonNull(snapshot, "snapshot");
            Objects.requireNonNull(occurredAt, "occurredAt");
        }
    }

    /**
     * A playback session crossed a diagnostic threshold: a stall for replay
     * data, a stall for the viewer's connection, a slow segment load or a
     * segment loaded again shortly after it was evicted.
     * Raised once per occurrence, for monitoring and for finding the cause
     * of slow playback. The kind says what happened. The session's
     * {@link dev.voldechse.replayframework.api.playback.PlaybackSession#metrics()}
     * give the measurements around it.
     *
     * @param sessionId playback session identifier
     * @param replayId replay identifier
     * @param viewerId viewer UUID
     * @param kind what happened
     * @param duration how long it took
     * @param occurredAt event timestamp
     */
    record PlaybackDiagnostic(
            PlaybackSessionId sessionId,
            ReplayId replayId,
            UUID viewerId,
            Kind kind,
            Duration duration,
            Instant occurredAt) implements ReplayEvent {
        /** Validates the event. */
        public PlaybackDiagnostic {
            Objects.requireNonNull(sessionId, "sessionId");
            Objects.requireNonNull(replayId, "replayId");
            Objects.requireNonNull(viewerId, "viewerId");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(duration, "duration");
            Objects.requireNonNull(occurredAt, "occurredAt");
        }

        /** What crossed a threshold. */
        public enum Kind {
            /** Playing waited for replay data longer than the stall threshold. */
            STALL,
            /**
             * Playing waited for the viewer's connection longer than the stall
             * threshold: the connection did not accept what was sent for longer
             * than the session's maximum outbound delay, so the playback paused
             * until the viewer received it.
             *
             * @since 1.0
             */
            VIEWER_STALL,
            /** A segment took longer than the slow-load threshold to reach memory. */
            SLOW_SEGMENT_LOAD,
            /** A segment was loaded again less than five seconds after it was evicted. */
            RELOAD_AFTER_EVICTION
        }
    }

    /**
     * Event for terminal recording completion.
     *
     * @param sessionId recording session identifier
     * @param replayId replay identifier
     * @param finalStatus terminal recording status
     * @param completionReason successful completion reason, when available
     * @param failureCode failure classification, when failed
     * @param occurredAt event timestamp
     */
    record RecordingCompleted(
            RecordingSessionId sessionId,
            ReplayId replayId,
            RecordingStatus finalStatus,
            Optional<ReplayCompletionReason> completionReason,
            Optional<ReplayFailureCode> failureCode,
            Instant occurredAt) implements ReplayEvent {
        /** Validates the mutually exclusive successful and failed outcomes. */
        public RecordingCompleted {
            Objects.requireNonNull(sessionId, "sessionId");
            Objects.requireNonNull(replayId, "replayId");
            Objects.requireNonNull(finalStatus, "finalStatus");
            Objects.requireNonNull(completionReason, "completionReason");
            Objects.requireNonNull(failureCode, "failureCode");
            Objects.requireNonNull(occurredAt, "occurredAt");
            if (finalStatus == RecordingStatus.AVAILABLE
                    && (completionReason.isEmpty() || failureCode.isPresent())) {
                throw new IllegalArgumentException(
                        "AVAILABLE completion requires a completion reason only");
            }
            if (finalStatus == RecordingStatus.FAILED
                    && (failureCode.isEmpty() || completionReason.isPresent())) {
                throw new IllegalArgumentException(
                        "FAILED completion requires a failure code only");
            }
            if (finalStatus != RecordingStatus.AVAILABLE
                    && finalStatus != RecordingStatus.FAILED) {
                throw new IllegalArgumentException(
                        "recording completion must be AVAILABLE or FAILED");
            }
        }
    }

    /**
     * A playback session opened: its scene is built and it accepts commands.
     * Raised once per session when its open stage completes. The session is
     * then paused at the start.
     *
     * @param sessionId playback session identifier
     * @param replayId replay identifier
     * @param viewerId viewer UUID
     * @param snapshot playback snapshot when the session opened
     * @param occurredAt event timestamp
     */
    record PlaybackOpened(
            PlaybackSessionId sessionId,
            ReplayId replayId,
            UUID viewerId,
            PlaybackSnapshot snapshot,
            Instant occurredAt) implements ReplayEvent {
        /** Validates event identity and snapshot. */
        public PlaybackOpened {
            Objects.requireNonNull(sessionId, "sessionId");
            Objects.requireNonNull(replayId, "replayId");
            Objects.requireNonNull(viewerId, "viewerId");
            Objects.requireNonNull(snapshot, "snapshot");
            Objects.requireNonNull(occurredAt, "occurredAt");
        }
    }

    /**
     * A playback session ended and released its viewer. Raised once per
     * session. Reaching the end of the recording is not a completion. It is a
     * {@link PlaybackStatusChanged} to {@link PlaybackStatus#ENDED}.
     *
     * <p>When {@link PlaybackEndReason#deliveredSynchronously()} is true for
     * the reason, listeners run on the server thread that ended the session:
     * for {@link PlaybackEndReason#VIEWER_DISCONNECTED} while the viewer is
     * still online and before Paper saves it, so an integration can restore
     * the player in the same tick. Such listeners must not block.</p>
     *
     * @param sessionId playback session identifier
     * @param replayId replay identifier
     * @param viewerId viewer UUID
     * @param finalStatus terminal playback status, CLOSED or FAILED
     * @param reason why the session ended
     * @param snapshot resulting playback snapshot
     * @param failureCode failure classification, when failed
     * @param occurredAt event timestamp
     */
    record PlaybackCompleted(
            PlaybackSessionId sessionId,
            ReplayId replayId,
            UUID viewerId,
            PlaybackStatus finalStatus,
            PlaybackEndReason reason,
            PlaybackSnapshot snapshot,
            Optional<ReplayFailureCode> failureCode,
            Instant occurredAt) implements ReplayEvent {
        /** Validates terminal status, reason, snapshot and failure-code consistency. */
        public PlaybackCompleted {
            Objects.requireNonNull(sessionId, "sessionId");
            Objects.requireNonNull(replayId, "replayId");
            Objects.requireNonNull(viewerId, "viewerId");
            Objects.requireNonNull(finalStatus, "finalStatus");
            Objects.requireNonNull(reason, "reason");
            Objects.requireNonNull(snapshot, "snapshot");
            Objects.requireNonNull(failureCode, "failureCode");
            Objects.requireNonNull(occurredAt, "occurredAt");
            if (finalStatus != PlaybackStatus.FAILED && finalStatus != PlaybackStatus.CLOSED) {
                throw new IllegalArgumentException("playback completion must be FAILED or CLOSED");
            }
            if (snapshot.status() != finalStatus) {
                throw new IllegalArgumentException("snapshot status must match final status");
            }
            if ((finalStatus == PlaybackStatus.FAILED) != (reason == PlaybackEndReason.FAILED)) {
                throw new IllegalArgumentException("only FAILED playback ends for reason FAILED");
            }
            if (finalStatus == PlaybackStatus.FAILED && failureCode.isEmpty()) {
                throw new IllegalArgumentException("FAILED playback requires a failure code");
            }
            if (finalStatus != PlaybackStatus.FAILED && failureCode.isPresent()) {
                throw new IllegalArgumentException(
                        "only FAILED playback may carry a failure code");
            }
        }
    }

    /**
     * Event for a viewer clicking an entity of the replay.
     *
     * @param sessionId playback session identifier
     * @param replayId replay identifier
     * @param viewerId viewer UUID
     * @param entity what the scene shows of the clicked entity
     * @param attack whether the viewer attacked instead of using it
     * @param hand the hand the viewer used
     * @param occurredAt event timestamp
     */
    record PlaybackEntityInteracted(
            PlaybackSessionId sessionId,
            ReplayId replayId,
            UUID viewerId,
            dev.voldechse.replayframework.api.replay.content.RecordedEntity entity,
            boolean attack,
            org.bukkit.inventory.EquipmentSlot hand,
            Instant occurredAt) implements ReplayEvent {
        /** Validates the event values. */
        public PlaybackEntityInteracted {
            Objects.requireNonNull(sessionId, "sessionId");
            Objects.requireNonNull(replayId, "replayId");
            Objects.requireNonNull(viewerId, "viewerId");
            Objects.requireNonNull(entity, "entity");
            Objects.requireNonNull(hand, "hand");
            Objects.requireNonNull(occurredAt, "occurredAt");
        }
    }

    /**
     * Event for a viewer clicking a block of the replay with recorded state,
     * such as a chest. Query its contents with
     * {@link dev.voldechse.replayframework.api.replay.content.ReplayMoment#container(net.kyori.adventure.key.Key, dev.voldechse.replayframework.api.recording.BlockPosition)}.
     *
     * @param sessionId playback session identifier
     * @param replayId replay identifier
     * @param viewerId viewer UUID
     * @param world the recorded world of the block
     * @param position the block's position
     * @param block the block's type, such as {@code minecraft:chest}
     * @param hand the hand the viewer used
     * @param occurredAt event timestamp
     */
    record PlaybackBlockInteracted(
            PlaybackSessionId sessionId,
            ReplayId replayId,
            UUID viewerId,
            net.kyori.adventure.key.Key world,
            dev.voldechse.replayframework.api.recording.BlockPosition position,
            net.kyori.adventure.key.Key block,
            org.bukkit.inventory.EquipmentSlot hand,
            Instant occurredAt) implements ReplayEvent {
        /** Validates the event values. */
        public PlaybackBlockInteracted {
            Objects.requireNonNull(sessionId, "sessionId");
            Objects.requireNonNull(replayId, "replayId");
            Objects.requireNonNull(viewerId, "viewerId");
            Objects.requireNonNull(world, "world");
            Objects.requireNonNull(position, "position");
            Objects.requireNonNull(block, "block");
            Objects.requireNonNull(hand, "hand");
            Objects.requireNonNull(occurredAt, "occurredAt");
        }
    }

    /**
     * Removes one event listener. Closing repeatedly has no effect.
     */
    interface Subscription extends AutoCloseable {
        @Override
        void close();
    }

    private static void requireNonNegative(Duration value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isNegative()) {
            throw new IllegalArgumentException(name + " must not be negative");
        }
    }
}
