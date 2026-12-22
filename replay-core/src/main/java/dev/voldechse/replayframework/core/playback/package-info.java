/**
 * Playing a replay to one viewer: the service that opens playbacks, its lifecycle
 * and its Guice module.
 *
 * <p>A {@code session} puts one playback together. Its {@code timeline} decides
 * what the viewer sees and when, from the {@code track}s it plays; {@code state}
 * answers what the scene does not show.</p>
 */
package dev.voldechse.replayframework.core.playback;
