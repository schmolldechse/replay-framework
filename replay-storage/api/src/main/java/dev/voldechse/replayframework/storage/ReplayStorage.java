package dev.voldechse.replayframework.storage;

import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.storage.identity.StoreId;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Internal port for staging, publishing and reading replay artifacts.
 *
 * <p>Every method blocks until its work is done, so it is called on a virtual
 * thread and never on the server thread. Interrupting the caller ends the wait
 * with an {@link java.io.InterruptedIOException}.</p>
 *
 * <p>This contract is not part of the public replay-api facade. Implementations must keep
 * backend paths and credentials behind this boundary.</p>
 */
public interface ReplayStorage {

    /**
     * Reads the identity the store carries.
     *
     * @return the identity, empty as long as no replay was ever put into the store
     * @throws IOException when the store could not be asked, or its identity is damaged
     */
    Optional<StoreId> identity() throws IOException;

    /**
     * Gives the store an identity unless it carries one. Of several callers,
     * also on other servers, one succeeds and all get its identity.
     *
     * @return the identity the store carries from now on
     */
    StoreId establishIdentity() throws IOException;

    /**
     * Creates one open staging area for a replay.
     *
     * @param replayId replay identity to stage
     * @return opaque staging handle
     */
    StagingReplay stage(ReplayId replayId) throws IOException;

    /**
     * Copies one complete local source file into an open staging area. Several
     * artifacts of one replay may be put at once.
     *
     * @param staging open staging handle
     * @param key destination artifact key
     * @param source complete local source file
     */
    void put(StagingReplay staging, ArtifactKey key, Path source) throws IOException;

    /**
     * Publishes the complete staged replay after its manifest commit marker exists.
     *
     * @param staging open staging handle
     */
    void publish(StagingReplay staging) throws IOException;

    /**
     * Reads a published artifact fully or over an optional half-open byte range.
     *
     * @param replayId published replay identity
     * @param key source artifact key
     * @param range optional range, empty requests the complete artifact
     * @param target local destination path outside the backend root
     * @return path of the atomically completed target
     */
    Path fetch(ReplayId replayId, ArtifactKey key, Optional<ByteRange> range, Path target) throws IOException;

    /**
     * Tests whether a regular artifact exists in the published namespace.
     *
     * @param replayId published replay identity
     * @param key artifact key
     */
    boolean exists(ReplayId replayId, ArtifactKey key) throws IOException;

    /**
     * Deletes published and staging data for one replay identity idempotently.
     *
     * @param replayId replay identity to remove
     */
    void delete(ReplayId replayId) throws IOException;

    /** Ends the use of the backend once what is running has finished. Nothing may be started afterwards. */
    default void close() throws IOException {
    }
}
