package dev.voldechse.replayframework.api.replay;

import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.metadata.ReplayMetadata;
import dev.voldechse.replayframework.api.metadata.ReplayMetadataKey;
import dev.voldechse.replayframework.api.query.ReplayPage;
import dev.voldechse.replayframework.api.query.ReplayQuery;
import dev.voldechse.replayframework.api.replay.content.RecordedReplay;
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
     * Opens an available replay for reading, without a viewer. To show it to a
     * player, open a playback instead.
     *
     * <p>The stage fails with {@link ReplayNotFoundException}, {@link
     * ReplayStateException} or {@link CorruptReplayException}, and with {@link
     * IncompatibleReplayException} when this server cannot read what was
     * recorded, for example because the replay needs another adapter.</p>
     *
     * @param replayId replay identifier
     * @return stage completed with the opened replay
     * @since 1.0
     */
    CompletionStage<RecordedReplay> open(ReplayId replayId);

    /**
     * Deletes a replay with its artifacts, its metadata and everything servers keep of it, such
     * as cached segments and report files; playbacks of it end, and a {@link RecordedReplay} of it
     * answers no further question. Available and failed replays can
     * be deleted; for one that is still recorded the stage fails with a status conflict. When the
     * store that holds the artifacts cannot be reached or is not configured on this server, the
     * stage fails and the replay stays as it is.
     *
     * <p>A deletion that began and could not finish makes the stage fail too. It is not undone:
     * the replay can no longer be played, and a server that reaches the store finishes the
     * deletion by itself. Calling this again tries it at once. The framework never deletes a
     * replay nobody asked it to delete.</p>
     *
     * @param replayId replay identifier
     * @return stage completed after deletion on this server; others that share the catalog drop
     *     what they keep of the replay soon after
     */
    CompletionStage<Void> delete(ReplayId replayId);

}
