package dev.voldechse.replayframework.api.replay;

import org.jspecify.annotations.Nullable;
import dev.voldechse.replayframework.api.failure.ReplayFailureCode;
import dev.voldechse.replayframework.api.failure.ReplayFailureException;

/**
 * An artifact of the replay is missing or fails an integrity or decoding
 * check.
 *
 * @since 1.0
 */
public final class CorruptReplayException extends ReplayFailureException {
    /**
     * Creates the failure of a replay whose stored data is damaged.
     *
     * @param message what is wrong
     * @param cause the failed check, or {@code null}
     */
    public CorruptReplayException(String message, @Nullable Throwable cause) {
        super(ReplayFailureCode.CORRUPT_DATA, message, cause);
    }
}
