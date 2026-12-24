/**
 * Playing a replay to one viewer: the service that opens playbacks, its lifecycle
 * and its Guice module.
 *
 * <p>A {@code session} puts one playback together. Its {@code timeline} decides
 * what the viewer sees and when, from the {@code track}s it plays. How a replay
 * is opened and what it says at a position does not depend on a viewer and is
 * in {@link dev.voldechse.replayframework.core.reading}.</p>
 */
package dev.voldechse.replayframework.core.playback;
