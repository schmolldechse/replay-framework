package dev.voldechse.replayframework.storage.provider;

import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.schema.Schema;
import dev.voldechse.replayframework.storage.ReplayStorage;
import java.nio.file.Path;

/**
 * Opens the stores of one kind, for example directories or S3 buckets.
 *
 * <p>The runtime finds providers through {@link java.util.ServiceLoader} in the
 * framework's own jar. What a kind of store can be configured with is known
 * only here.</p>
 */
public interface StorageProvider {

    /** The name of the kind, as {@code type} of a configured store selects it. */
    String type();

    /** The settings a store of this kind takes besides its {@code type}. */
    Schema settings();

    /**
     * Opens a store without contacting it.
     *
     * @param settings values that fit {@link #settings()}
     * @param dataDirectory the directory relative paths of the settings start from
     * @throws IllegalArgumentException when the values do not fit together
     */
    ReplayStorage open(Document settings, Path dataDirectory);
}
