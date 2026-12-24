/**
 * Reads replays for playbacks, for plugins without a viewer and for the packet inspection.
 *
 * <p>{@link dev.voldechse.replayframework.core.reading.ReplayOpener} opens a replay. {@code track}
 * reads its tracks, {@code cache} keeps their segments on disk, and {@code moment} interprets them
 * at a position. Nothing here knows of a viewer or a playback.</p>
 */
package dev.voldechse.replayframework.core.reading;
