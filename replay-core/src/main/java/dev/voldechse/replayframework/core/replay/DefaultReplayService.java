package dev.voldechse.replayframework.core.replay;

import dev.voldechse.replayframework.api.failure.ReplayStorageException;
import dev.voldechse.replayframework.api.replay.ReplayNotFoundException;
import com.google.inject.Inject;
import dev.voldechse.replayframework.adapter.AdapterDescriptor;
import dev.voldechse.replayframework.adapter.ReplayAdapter;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.metadata.ReplayMetadata;
import dev.voldechse.replayframework.api.metadata.ReplayMetadataKey;
import dev.voldechse.replayframework.api.query.ReplayPage;
import dev.voldechse.replayframework.api.query.ReplayQuery;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.api.replay.ReplayService;
import dev.voldechse.replayframework.api.replay.ReplaySummary;
import dev.voldechse.replayframework.core.metadata.MetadataDecoder;
import dev.voldechse.replayframework.core.port.ReplayRepository;
import dev.voldechse.replayframework.storage.ReplayStorage;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.Supplier;

/** Public replay-catalog facade backed by the internal repository and storage ports. */
public final class DefaultReplayService implements ReplayService {
    private final ReplayRepository repository;
    private final ReplayStorage storage;
    private final Supplier<AdapterDescriptor> activeAdapter;
    private final MetadataDecoder metadataDecoder;

    @Inject
    public DefaultReplayService(
            ReplayRepository repository,
            ReplayStorage storage,
            ReplayAdapter adapter,
            MetadataDecoder metadataDecoder) {
        this(repository, storage, Objects.requireNonNull(adapter, "adapter")::descriptor, metadataDecoder);
    }

    /**
     * Creates the service with the descriptor of the active adapter.
     *
     * @param repository catalog
     * @param storage artifact storage
     * @param activeAdapter descriptor of the adapter that plays replays on this server
     * @param metadataDecoder shared metadata decoder
     */
    public DefaultReplayService(
            ReplayRepository repository,
            ReplayStorage storage,
            Supplier<AdapterDescriptor> activeAdapter,
            MetadataDecoder metadataDecoder) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.storage = Objects.requireNonNull(storage, "storage");
        this.activeAdapter = Objects.requireNonNull(activeAdapter, "activeAdapter");
        this.metadataDecoder = Objects.requireNonNull(metadataDecoder, "metadataDecoder");
    }

    @Override
    public CompletionStage<Optional<ReplayMetadata>> find(ReplayId replayId) {
        Objects.requireNonNull(replayId, "replayId");
        return repository.find(replayId).thenApply(row -> row.map(this::metadata));
    }

    @Override
    public CompletionStage<ReplayPage<ReplayMetadata>> query(ReplayQuery query) {
        Objects.requireNonNull(query, "query");
        return repository.page(query).thenApply(page -> new ReplayPage<>(
                page.items().stream().map(this::metadata).toList(),
                page.nextCursor(), page.totalCount()));
    }

    @Override
    public CompletionStage<ReplayPage<ReplaySummary>> querySummaries(ReplayQuery query) {
        Objects.requireNonNull(query, "query");
        return repository.page(query).thenApply(page -> new ReplayPage<>(
                page.items().stream().map(this::summary).toList(),
                page.nextCursor(), page.totalCount()));
    }

    @Override
    public CompletionStage<List<String>> metadataValues(ReplayMetadataKey<String> key, int limit) {
        Objects.requireNonNull(key, "key");
        if (limit <= 0) {
            throw new IllegalArgumentException("limit must be positive");
        }
        return repository.metadataValues(key.key(), limit);
    }

    @Override
    public CompletionStage<Void> delete(ReplayId replayId) {
        Objects.requireNonNull(replayId, "replayId");
        return repository.find(replayId).thenCompose(found -> {
            ReplayRepository.ReplayRow row = found.orElseThrow(
                    () -> new ReplayNotFoundException(replayId));
            // A replay still being recorded or already being deleted is refused by the transition.
            RecordingStatus expected = row.status() == RecordingStatus.FAILED
                    ? RecordingStatus.FAILED
                    : RecordingStatus.AVAILABLE;
            return repository.transition(new ReplayRepository.ReplayTransition(
                            replayId,
                            expected,
                            RecordingStatus.DELETING,
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty()))
                    .thenCompose(ignored -> storage.delete(replayId).exceptionallyCompose(failure ->
                            CompletableFuture.failedFuture(ReplayStorageException.storage(
                                    "the storage could not delete replay " + replayId, failure))))
                    .thenCompose(ignored -> repository.delete(replayId));
        });
    }

    private ReplayMetadata metadata(ReplayRepository.ReplayRow row) {
        return metadataDecoder.decode(
                row.replayId(),
                row.title(),
                row.description(),
                row.metadataRevision(),
                row.metadata());
    }

    private ReplaySummary summary(ReplayRepository.ReplayRow row) {
        return new ReplaySummary(
                row.replayId(),
                row.title(),
                row.description(),
                row.status(),
                row.adapterId(),
                Duration.ofNanos(row.durationNanos()),
                row.createdAt(),
                row.totalBytes(),
                CompatibilityCheck.ofCatalog(new CompatibilityCheck.Identity(
                        row.formatVersion(), row.adapterId(), row.protocolVersion(), row.payloadVersion()),
                        activeAdapter.get()));
    }
}
