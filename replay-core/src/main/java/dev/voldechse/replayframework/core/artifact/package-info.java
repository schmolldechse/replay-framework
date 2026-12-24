/**
 * The files of a replay between the server and its stores: which store holds
 * them ({@code ReplayStores}), how they get there ({@code
 * ReplayArtifactPublisher}) and how they are read and checked ({@code
 * ReplayArtifactReader}).
 *
 * <p>The catalog row of a replay names its store. Nothing here or elsewhere
 * assumes that a replay lies in the store that new recordings go to.</p>
 */
package dev.voldechse.replayframework.core.artifact;
