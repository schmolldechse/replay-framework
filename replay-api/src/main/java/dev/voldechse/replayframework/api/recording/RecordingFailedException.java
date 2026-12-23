package dev.voldechse.replayframework.api.recording;

import org.jspecify.annotations.Nullable;
import dev.voldechse.replayframework.api.failure.ReplayFailureCode;
import dev.voldechse.replayframework.api.failure.ReplayFailureException;
import dev.voldechse.replayframework.api.id.ReplayId;
import java.util.Objects;

/**
 * A recording could not be started or finalized.
 *
 * @since 1.0
 */
public final class RecordingFailedException extends ReplayFailureException {
    private final transient ReplayId replayId;

    /**
     * Creates the failure of a recording.
     *
     * @param replayId the replay of the recording
     * @param code the classification
     * @param stage the step that failed
     * @param cause the underlying failure, or {@code null}
     */
    public RecordingFailedException(ReplayId replayId, ReplayFailureCode code, String stage, @Nullable Throwable cause) {
        super(code, "recording " + replayId + " failed: " + stage, cause);
        this.replayId = Objects.requireNonNull(replayId, "replayId");
    }

    /** {@return the replay of the recording} */
    public ReplayId replayId() {
        return replayId;
    }
}
