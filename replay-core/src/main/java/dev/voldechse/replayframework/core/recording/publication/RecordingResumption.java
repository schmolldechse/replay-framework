package dev.voldechse.replayframework.core.recording.publication;

import dev.voldechse.replayframework.api.id.ReplayId;
import java.nio.file.Path;

/** Continues the publication of a recording that was sealed before its server stopped. */
public interface RecordingResumption {

    /**
     * Starts the publication of the sealed recording in a workspace, unless there is none to continue.
     *
     * @param replayId the replay
     * @param workspace the workspace of the replay
     * @return whether a publication was started, it goes on in the background
     */
    boolean resume(ReplayId replayId, Path workspace);
}
