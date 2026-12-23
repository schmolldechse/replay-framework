/**
 * Reading a replay, whoever wants to know: a playback, a plugin that asks for
 * a state without a viewer, or the packet inspection.
 *
 * <p>{@link dev.voldechse.replayframework.core.reading.ReplayOpener} is the one
 * way to open a replay. {@code track} reads its tracks, {@code cache} keeps
 * their segments on disk, and {@code moment} says what they mean at a
 * position. Nothing here knows of a viewer or a playback.</p>
 */
package dev.voldechse.replayframework.core.reading;
