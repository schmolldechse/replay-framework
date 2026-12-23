package dev.voldechse.replayframework.api.failure;

import org.jspecify.annotations.Nullable;
import java.util.Objects;

/**
 * A recording or a replay is unplayable or an operation on it broke down. In
 * contrast to the other failures, these carry the {@link ReplayFailureCode}
 * that events and sessions report for the same failure.
 *
 * @since 1.0
 */
public abstract class ReplayFailureException extends ReplayException {
    /** The classification of this failure. */
    private final ReplayFailureCode code;

    /**
     * Creates a classified failure of a recording or a replay.
     *
     * @param code the classification
     * @param message what happened
     * @param cause the underlying failure, or {@code null}
     */
    protected ReplayFailureException(ReplayFailureCode code, String message, @Nullable Throwable cause) {
        super(message, cause);
        this.code = Objects.requireNonNull(code, "code");
    }

    /** {@return the classification of this failure} */
    public ReplayFailureCode code() {
        return code;
    }
}
