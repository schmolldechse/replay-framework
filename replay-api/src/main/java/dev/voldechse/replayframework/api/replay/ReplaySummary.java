package dev.voldechse.replayframework.api.replay;

import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * Read-only catalog projection used when a replay list needs fixed replay fields.
 *
 * @param replayId replay identifier
 * @param title replay title
 * @param description replay description
 * @param status current catalog status
 * @param adapterId version adapter identifier
 * @param duration recorded replay duration
 * @param createdAt catalog creation timestamp
 * @param startedAt when the recording began, which is position zero of the
 *                  replay; empty when it never did
 * @param totalBytes total published replay bytes
 * @param compatibility whether this server can play the replay, judged from
 *                      the catalog; features and the packet registry are
 *                      checked when the replay is opened
 */
public record ReplaySummary(
        ReplayId replayId,
        String title,
        String description,
        RecordingStatus status,
        String adapterId,
        Duration duration,
        Instant createdAt,
        Optional<Instant> startedAt,
        long totalBytes,
        ReplayCompatibility compatibility) {

    /** Validates the immutable values exposed to public consumers. */
    public ReplaySummary {
        Objects.requireNonNull(replayId, "replayId");
        requireNonBlank(title, "title");
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(status, "status");
        requireNonBlank(adapterId, "adapterId");
        Objects.requireNonNull(duration, "duration");
        if (duration.isNegative()) {
            throw new IllegalArgumentException("duration must not be negative");
        }
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(startedAt, "startedAt");
        if (totalBytes < 0) {
            throw new IllegalArgumentException("totalBytes must not be negative");
        }
        Objects.requireNonNull(compatibility, "compatibility");
    }

    private static void requireNonBlank(String value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }
}
