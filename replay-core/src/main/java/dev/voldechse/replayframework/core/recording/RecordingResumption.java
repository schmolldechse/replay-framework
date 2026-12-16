package dev.voldechse.replayframework.core.recording;

import dev.voldechse.replayframework.api.id.ReplayId;
import java.nio.file.Path;
import java.util.concurrent.CompletionStage;

/** Continues the publication of a recording that was sealed before its server stopped. */
public interface RecordingResumption {

    /**
     * Starts the publication of the sealed recording in a workspace, unless there is none to continue.
     *
     * @param replayId the replay
     * @param workspace the workspace of the replay
     * @return completes with whether a publication was started; it does not wait for its end
     */
    CompletionStage<Boolean> resume(ReplayId replayId, Path workspace);
}
