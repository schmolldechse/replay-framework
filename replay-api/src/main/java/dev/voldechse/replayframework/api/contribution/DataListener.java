package dev.voldechse.replayframework.api.contribution;

import java.util.List;

/**
 * Gets a plugin's data while a replay plays. Called on the server thread, in
 * the order of the timeline.
 *
 * @param <T> the value
 * @since 1.0
 */
public interface DataListener<T> {

    /**
     * The whole state at a point of the timeline: forget what was shown and
     * show this. An empty list means nothing is there.
     *
     * @param playback the playback
     * @param state the values
     * @since 1.0
     */
    void state(DataPlayback playback, List<T> state);

    /**
     * One value of the stream.
     *
     * @param playback the playback
     * @param value the value
     * @param catchingUp whether the value lies before the position a seek went
     *                   to; such a value is applied and not presented
     * @since 1.0
     */
    void value(DataPlayback playback, T value, boolean catchingUp);

    /**
     * The playback ended, however it ended.
     *
     * @param playback the playback
     * @since 1.0
     */
    void end(DataPlayback playback);
}
