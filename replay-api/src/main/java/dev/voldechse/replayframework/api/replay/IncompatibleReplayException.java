package dev.voldechse.replayframework.api.replay;

import dev.voldechse.replayframework.api.failure.ReplayFailureCode;
import dev.voldechse.replayframework.api.failure.ReplayFailureException;
import dev.voldechse.replayframework.api.id.ReplayId;
import java.util.Objects;

/**
 * This server cannot play the replay; {@link #compatibility()} says why.
 *
 * @since 1.0
 */
public final class IncompatibleReplayException extends ReplayFailureException {
    private final transient ReplayId replayId;
    private final transient ReplayCompatibility compatibility;

    /**
     * @param replayId the replay
     * @param compatibility why it cannot be played; never {@code Playable}
     */
    public IncompatibleReplayException(ReplayId replayId, ReplayCompatibility compatibility) {
        super(codeOf(compatibility), "replay " + replayId + " cannot be played: " + compatibility.describe(), null);
        this.replayId = Objects.requireNonNull(replayId, "replayId");
        this.compatibility = compatibility;
    }

    private static ReplayFailureCode codeOf(ReplayCompatibility compatibility) {
        Objects.requireNonNull(compatibility, "compatibility");
        if (compatibility.playable()) {
            throw new IllegalArgumentException("a playable replay is not incompatible");
        }
        return compatibility instanceof ReplayCompatibility.AdapterMissing
                || compatibility instanceof ReplayCompatibility.AdapterMismatch
                ? ReplayFailureCode.INCOMPATIBLE_ADAPTER
                : ReplayFailureCode.UNSUPPORTED_FORMAT;
    }

    /** @return the replay */
    public ReplayId replayId() {
        return replayId;
    }

    /** @return why the replay cannot be played */
    public ReplayCompatibility compatibility() {
        return compatibility;
    }
}
