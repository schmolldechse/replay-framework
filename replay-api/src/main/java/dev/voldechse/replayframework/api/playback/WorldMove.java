package dev.voldechse.replayframework.api.playback;

import dev.voldechse.replayframework.api.replay.content.RecordedWorld;
import java.util.concurrent.CompletionStage;

/**
 * Moves the viewer for a world switch. The playback sends no replay packets while the move is
 * running.
 */
@FunctionalInterface
public interface WorldMove {

    /**
     * Moves the viewer into a live world that fits the recorded world, for
     * example by teleporting it. The returned stage completes once the viewer
     * arrived. The playback then checks the world the viewer is in.
     *
     * @param target the recorded world the playback switches to
     * @return completed when the viewer arrived, failed when it did not move
     */
    CompletionStage<Void> moveViewer(RecordedWorld target);
}
