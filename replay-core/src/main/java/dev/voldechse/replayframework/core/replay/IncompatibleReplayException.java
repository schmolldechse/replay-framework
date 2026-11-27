package dev.voldechse.replayframework.core.replay;

import dev.voldechse.replayframework.api.replay.ReplayCompatibility;
import java.util.Objects;

/** Thrown when a replay cannot be played; carries the reason. */
public final class IncompatibleReplayException extends RuntimeException {

    private final transient ReplayCompatibility compatibility;

    /**
     * Creates the exception for one replay.
     *
     * @param replay the replay, for the message
     * @param compatibility why it cannot be played; never {@code Playable}
     */
    public IncompatibleReplayException(Object replay, ReplayCompatibility compatibility) {
        super("replay " + replay + " cannot be played: "
                + Objects.requireNonNull(compatibility, "compatibility").describe());
        if (compatibility.playable()) {
            throw new IllegalArgumentException("a playable replay is not incompatible");
        }
        this.compatibility = compatibility;
    }

    /** Why the replay cannot be played. */
    public ReplayCompatibility compatibility() {
        return compatibility;
    }

    /** Whether the reason is the adapter rather than the format. */
    public boolean adapterRelated() {
        return compatibility instanceof ReplayCompatibility.AdapterMissing
                || compatibility instanceof ReplayCompatibility.AdapterMismatch;
    }
}
