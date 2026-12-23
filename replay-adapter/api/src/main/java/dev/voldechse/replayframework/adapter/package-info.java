/**
 * The interface between the framework and the adapter of one server version:
 * the adapter itself, how it is found, and its registry of protocol packets.
 *
 * <p>What an adapter does lives in a package each: {@code capture},
 * {@code checkpoint}, {@code replay}, {@code content}, {@code playback} and
 * {@code inspect}.</p>
 *
 * <p>Not a stable API: it follows the server internals it binds to and may
 * change in any release.
 */
package dev.voldechse.replayframework.adapter;
