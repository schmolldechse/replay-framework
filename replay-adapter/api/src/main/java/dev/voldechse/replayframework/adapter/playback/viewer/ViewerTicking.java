package dev.voldechse.replayframework.adapter.playback.viewer;

import dev.voldechse.replayframework.api.playback.PlaybackSpeed;

/**
 * The simulation of the viewer's client. A client counts the world on by
 * itself: projectiles fly, items fall and rain falls whether or not frames
 * arrive. The playback owns that count for the whole playback: it stands
 * while the playback does and runs at the playback's speed while it plays.
 */
public interface ViewerTicking {

    /**
     * Sets how the viewer's client simulates. The playback calls it at every
     * change of its status or speed, also when the client may have lost its
     * state, such as after a world change, so it takes effect in order with
     * the frames queued before.
     *
     * @param running whether the playback runs; the client's simulation stands otherwise
     * @param speed the playback's speed; the client simulates at this multiple of its normal rate
     */
    void simulate(boolean running, PlaybackSpeed speed);
}
