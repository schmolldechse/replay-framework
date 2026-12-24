/**
 * Recording replays: the service that starts recordings, its lifecycle and its
 * Guice module.
 *
 * <p>A {@code session} is one recording from its start to its end. Its
 * {@code writer} puts what was captured into {@code track}s, {@code publication}
 * turns the sealed workspace into a replay, and {@code recovery} takes care of
 * what a stopped server left behind.</p>
 */
package dev.voldechse.replayframework.core.recording;
