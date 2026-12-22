package dev.voldechse.replayframework.api.replay;

import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.metadata.ReplayMetadata;
import dev.voldechse.replayframework.api.metadata.ReplayMetadataKey;
import dev.voldechse.replayframework.api.query.ReplayPage;
import dev.voldechse.replayframework.api.query.ReplayQuery;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletionStage;

/**
 * Asynchronous public facade for replay catalog operations.
 */
public interface ReplayService {
    /**
     * Finds one replay by identifier.
     *
     * <p>The returned snapshot has the same typed values as
     * {@link dev.voldechse.replayframework.api.metadata.ReplayMetadataService#get(ReplayId)}.
     * Values this server cannot decode are available separately through
     * {@link ReplayMetadata#unknownValues()}.</p>
     *
     * @param replayId replay identifier
     * @return stage completed with the replay metadata when present
     */
    CompletionStage<Optional<ReplayMetadata>> find(ReplayId replayId);

    /**
     * Executes a PostgreSQL-independent typed query.
     *
     * @param query immutable query AST
     * @return stage completed with one result page
     */
    CompletionStage<ReplayPage<ReplayMetadata>> query(ReplayQuery query);

    /**
     * Executes a catalog query and returns fixed replay fields needed by list views.
     *
     * @param query immutable query AST
     * @return stage completed with one summary page
     */
    CompletionStage<ReplayPage<ReplaySummary>> querySummaries(ReplayQuery query);

    /**
     * Lists the different values a text metadata key has among available replays, for example
     * the categories in use.
     *
     * @param key metadata key
     * @param limit most values to return
     * @return stage completed with the values in alphabetical order
     */
    CompletionStage<List<String>> metadataValues(ReplayMetadataKey<String> key, int limit);

    /**
     * Deletes a replay and its artifacts asynchronously. Available and failed replays can be
     * deleted, and one whose deletion was started before and did not finish; for any other the
     * stage fails with a status conflict. When the store that holds the artifacts cannot be
     * reached or is not configured on this server, the stage fails and the replay stays as it is.
     *
     * @param replayId replay identifier
     * @return stage completed after deletion
     */
    CompletionStage<Void> delete(ReplayId replayId);

}
