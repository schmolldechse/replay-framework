package dev.voldechse.replayframework.api.playback;

import dev.voldechse.replayframework.api.failure.ReplayException;

/**
 * The viewer cannot be placed where the recorded world can be shown: the live
 * world does not fit it, or the target is not usable.
 *
 * @since 1.0
 */
public final class ViewerPlacementException extends ReplayException {
    /**
     * Creates the failure to place a viewer.
     *
     * @param message why the viewer cannot be placed
     */
    public ViewerPlacementException(String message) {
        super(message, null);
    }
}
