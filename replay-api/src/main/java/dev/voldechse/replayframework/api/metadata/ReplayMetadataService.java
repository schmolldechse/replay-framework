package dev.voldechse.replayframework.api.metadata;

import dev.voldechse.replayframework.api.id.ReplayId;
import java.util.List;
import java.util.concurrent.CompletionStage;
import org.bukkit.plugin.Plugin;

/**
 * Public facade for typed metadata registration and revisioned mutations.
 */
public interface ReplayMetadataService {
    /**
     * Registers one namespaced typed metadata key until its plugin is disabled.
     * Stored values of a released key are read as unknown values.
     *
     * @param owner the plugin the key belongs to
     * @param key metadata key definition
     * @param <T> key value type
     * @throws IllegalArgumentException when another key has this name
     * @throws IllegalStateException when the plugin is not enabled
     */
    <T> void register(Plugin owner, ReplayMetadataKey<T> key);

    /**
     * The registered keys, for callers that handle values whose keys they do
     * not define.
     *
     * @return the keys, ordered by their name
     */
    List<ReplayMetadataKey<?>> keys();

    /**
     * Loads the current metadata snapshot asynchronously.
     *
     * <p>A stored key this server does not know does not fail the snapshot.
     * It is available through {@link ReplayMetadata#unknownValues()}.</p>
     *
     * @param replayId replay identifier
     * @return current snapshot
     */
    CompletionStage<ReplayMetadata> get(ReplayId replayId);

    /**
     * Applies one optimistic-locking mutation atomically.
     *
     * @param mutation immutable metadata mutation
     * @return resulting current snapshot
     */
    CompletionStage<ReplayMetadata> apply(MetadataMutation mutation);

    /**
     * Loads the complete immutable metadata revision history. It begins with
     * revision zero, the state the recording left, and ends with the current
     * one, so it is never empty.
     *
     * @param replayId replay identifier
     * @return revisions in ascending revision order
     */
    CompletionStage<List<MetadataRevision>> history(ReplayId replayId);

}
