package dev.voldechse.replayframework.api.replay;

import dev.voldechse.replayframework.api.failure.ReplayFailureCode;
import dev.voldechse.replayframework.api.failure.ReplayFailureException;
import dev.voldechse.replayframework.api.id.ReplayId;
import java.util.Objects;

/**
 * This server cannot use the replay; {@link #compatibility()} says why.
 *
 * @since 1.0
 */
public final class IncompatibleReplayException extends ReplayFailureException {
    private final transient ReplayId replayId;
    private final transient ReplayCompatibility compatibility;

    /**
     * Creates the failure of a replay this server cannot use.
     *
     * @param replayId the replay
     * @param compatibility why it cannot be played; never {@code Playable}
     */
    public IncompatibleReplayException(ReplayId replayId, ReplayCompatibility compatibility) {
        super(codeOf(compatibility), "replay " + replayId + " cannot be used here: " + compatibility.describe(), null);
        this.replayId = Objects.requireNonNull(replayId, "replayId");
        this.compatibility = compatibility;
    }

    private static ReplayFailureCode codeOf(ReplayCompatibility compatibility) {
        return switch (Objects.requireNonNull(compatibility, "compatibility")) {
            case ReplayCompatibility.Playable ignored ->
                    throw new IllegalArgumentException("a playable replay is not incompatible");
            case ReplayCompatibility.AdapterMissing ignored -> ReplayFailureCode.INCOMPATIBLE_ADAPTER;
            case ReplayCompatibility.ProtocolUntested ignored -> ReplayFailureCode.INCOMPATIBLE_ADAPTER;
            case ReplayCompatibility.AdapterMismatch ignored -> ReplayFailureCode.INCOMPATIBLE_ADAPTER;
            case ReplayCompatibility.UnsupportedFormat ignored -> ReplayFailureCode.UNSUPPORTED_FORMAT;
            case ReplayCompatibility.UnknownRequiredFeatures ignored -> ReplayFailureCode.UNSUPPORTED_FORMAT;
            case ReplayCompatibility.StoreMissing ignored -> ReplayFailureCode.STORAGE_ERROR;
            case ReplayCompatibility.StoreUnreachable ignored -> ReplayFailureCode.STORAGE_ERROR;
        };
    }

    /** {@return the replay} */
    public ReplayId replayId() {
        return replayId;
    }

    /** {@return why the replay cannot be played} */
    public ReplayCompatibility compatibility() {
        return compatibility;
    }
}
