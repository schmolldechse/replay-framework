package dev.voldechse.replayframework.api.recording;

import dev.voldechse.replayframework.api.event.ReplayEventPublisher;
import dev.voldechse.replayframework.api.failure.ReplayFailureCode;

import dev.voldechse.replayframework.api.id.RecordingSessionId;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.marker.MarkerKey;
import dev.voldechse.replayframework.api.marker.ReplayMarkers;
import org.jspecify.annotations.Nullable;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletionStage;

/**
 * Public handle for one recording lifecycle.
 *
 * <p>Stopping is the only recording mutation exposed to integrators. Capture
 * queues, writers, segment rotation and finalization remain internal.</p>
 */
public interface RecordingSession {
    /**
     * Returns this recording session's identifier.
     *
     * @return recording session identifier
     */
    RecordingSessionId id();

    /**
     * Returns the replay catalog identifier produced by this recording.
     *
     * @return replay identifier
     */
    ReplayId replayId();

    /**
     * Returns the current lifecycle status.
     *
     * @return recording status
     */
    RecordingStatus status();

    /**
     * Returns an immutable point-in-time metrics snapshot.
     *
     * @return metrics snapshot
     */
    Metrics metrics();

    /**
     * Returns the stable failure classification, when the session failed.
     *
     * @return failure code, or empty when none is available
     */
    Optional<ReplayFailureCode> failureCode();

    /**
     * Returns a safe diagnostic description, when the session failed.
     *
     * @return failure description, or empty when none is available
     */
    Optional<String> failureDescription();

    /**
     * Ends the recording and requests its finalization. The replay lasts until
     * the moment of the first call. Repeated calls share the same lifecycle
     * result and never start a second finalizer.
     *
     * @return stage completed with the terminal session view
     */
    CompletionStage<RecordingSession> stop();

    /**
     * Completes when this recording has reached its terminal status, whether
     * it was stopped, ran out of its budget or failed. The value has the data
     * of the event that {@link ReplayEventPublisher} reports for a completed
     * recording.
     *
     * @return a stage that completes when the recording ends, and never exceptionally
     * @since 1.0
     */
    CompletionStage<ReplayEventPublisher.RecordingCompleted> completion();

    /**
     * Marks the current time of the recording. The markers are written to the
     * replay while it is recorded, see {@link ReplayMarkers#KEY}.
     *
     * @param key the kind of the marker
     * @param value the data of the marker, {@code null} only for a kind without data
     * @param style how the marker looks in the playback overlay, a MiniMessage
     *     text of which the first colour is used
     * @param <T> the type of the data
     * @return the outcome: {@link MarkResult#KEPT}, or why the marker was not kept: the
     *     recording is not running, the replay has {@link ReplayMarkers#MAX_MARKERS}
     *     markers or the data is longer than {@link ReplayMarkers#MAX_DATA_LENGTH}
     */
    <T> MarkResult mark(MarkerKey<T> key, @Nullable T value, String style);

    /**
     * Marks the current time with the default look.
     *
     * @param key the kind of the marker
     * @param value the data of the marker, {@code null} only for a kind without data
     * @param <T> the type of the data
     * @return the outcome, see {@link #mark(MarkerKey, Object, String)}
     */
    <T> MarkResult mark(MarkerKey<T> key, @Nullable T value);

    /**
     * Marks the current time with no data.
     *
     * @return the outcome, see {@link #mark(MarkerKey, Object, String)}
     */
    default MarkResult mark() {
        return mark(ReplayMarkers.PLAIN, null);
    }

    /**
     * Immutable recording progress metrics.
     *
     * @param duration elapsed recording duration, fixed once the recording ended
     * @param totalBytes total uncompressed captured bytes
     * @param packetCount captured packet count
     * @param segmentCount completed or active segment count
     * @param checkpointCount checkpoint count
     */
    record Metrics(
            Duration duration,
            long totalBytes,
            long packetCount,
            long segmentCount,
            long checkpointCount) {
        /** Validates that a metrics snapshot cannot contain negative values. */
        public Metrics {
            Objects.requireNonNull(duration, "duration");
            if (duration.isNegative()) {
                throw new IllegalArgumentException("duration must not be negative");
            }
            if (totalBytes < 0 || packetCount < 0 || segmentCount < 0 || checkpointCount < 0) {
                throw new IllegalArgumentException("metrics counters must not be negative");
            }
        }
    }
}
