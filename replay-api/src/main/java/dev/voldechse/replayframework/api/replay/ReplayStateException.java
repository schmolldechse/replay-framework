package dev.voldechse.replayframework.api.replay;

import dev.voldechse.replayframework.api.failure.ReplayException;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import java.util.Objects;

/**
 * The replay is not in the status the operation needs, for example it is still
 * recorded, or its status changed while the operation ran.
 *
 * @since 1.0
 */
public final class ReplayStateException extends ReplayException {
    private final transient ReplayId replayId;
    /** The status the operation needs. */
    private final RecordingStatus requiredStatus;

    /**
     * Creates the failure of an operation that needs another status.
     *
     * @param replayId the replay
     * @param requiredStatus the status the operation needs it to have
     */
    public ReplayStateException(ReplayId replayId, RecordingStatus requiredStatus) {
        super("replay " + replayId + " is not " + requiredStatus, null);
        this.replayId = Objects.requireNonNull(replayId, "replayId");
        this.requiredStatus = Objects.requireNonNull(requiredStatus, "requiredStatus");
    }

    /** {@return the replay} */
    public ReplayId replayId() {
        return replayId;
    }

    /** {@return the status the operation needs} */
    public RecordingStatus requiredStatus() {
        return requiredStatus;
    }
}
