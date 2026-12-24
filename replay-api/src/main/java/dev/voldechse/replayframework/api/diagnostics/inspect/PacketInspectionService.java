package dev.voldechse.replayframework.api.diagnostics.inspect;

import dev.voldechse.replayframework.api.id.ReplayId;
import java.util.concurrent.CompletionStage;

/**
 * Opens stored replays for inspection.
 *
 * <p>An inspection shows the contents of packets. Checking who may see them
 * and recording who did is the caller's task.</p>
 */
public interface PacketInspectionService {

    /**
     * Whether the configuration allows inspections.
     *
     * @return {@code false} when {@link #open} always fails
     */
    boolean enabled();

    /**
     * Opens a published replay.
     *
     * @param replayId a published replay
     * @return the inspection, which the caller has to close
     */
    CompletionStage<PacketInspection> open(ReplayId replayId);
}
