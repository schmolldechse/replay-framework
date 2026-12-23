package dev.voldechse.replayframework.api.playback;

import dev.voldechse.replayframework.api.replay.content.RecordedWorld;
import java.util.concurrent.CompletionStage;

/**
 * Moves the viewer for a world switch. The playback holds back every replay
 * packet while the move runs: nothing of the old world reaches the viewer
 * after it arrived, and nothing of the new world before.
 */
@FunctionalInterface
public interface WorldMove {

    /**
     * Moves the viewer into a live world that fits the recorded world, for
     * example by teleporting it. The returned stage completes once the viewer
     * arrived; the playback then checks the world the viewer is in.
     *
     * @param target the recorded world the playback switches to
     * @return completed when the viewer arrived; failed when it did not move
     */
    CompletionStage<Void> moveViewer(RecordedWorld target);
}
