package dev.voldechse.replayframework.core.replay;

import com.google.inject.Inject;
import dev.voldechse.replayframework.adapter.AdapterDescriptor;
import dev.voldechse.replayframework.adapter.ReplayAdapter;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.metadata.ReplayMetadata;
import dev.voldechse.replayframework.api.metadata.ReplayMetadataKey;
import dev.voldechse.replayframework.api.query.ReplayPage;
import dev.voldechse.replayframework.api.query.ReplayQuery;
import dev.voldechse.replayframework.api.replay.ReplayService;
import dev.voldechse.replayframework.api.replay.ReplaySummary;
import dev.voldechse.replayframework.api.replay.content.RecordedReplay;
import dev.voldechse.replayframework.core.artifact.ReplayStores;
import dev.voldechse.replayframework.core.async.Background;
import dev.voldechse.replayframework.core.metadata.MetadataDecoder;
import dev.voldechse.replayframework.core.port.ReplayRepository;
import dev.voldechse.replayframework.core.reading.ReadableReplay;
import dev.voldechse.replayframework.core.reading.ReplayOpener;
import dev.voldechse.replayframework.core.replay.removal.ReplayRemoval;
import dev.voldechse.replayframework.storage.identity.StoreId;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/** Public replay-catalog facade backed by the internal repository and storage ports. */
public final class DefaultReplayService implements ReplayService {
    private final ReplayRepository repository;
    private final ReplayStores stores;
    private final ReplayRemoval removal;
    private final ReplayOpener opener;
    private final Supplier<AdapterDescriptor> activeAdapter;
    private final MetadataDecoder metadataDecoder;
    private final Executor executor;

    @Inject
    public DefaultReplayService(
            ReplayRepository repository,
            ReplayStores stores,
            ReplayRemoval removal,
            ReplayOpener opener,
            ReplayAdapter adapter,
            MetadataDecoder metadataDecoder,
            Executor executor) {
        this(repository, stores, removal, opener, Objects.requireNonNull(adapter, "adapter")::descriptor,
                metadataDecoder, executor);
    }

    /**
     * Creates the service with the descriptor of the active adapter.
     *
     * @param repository catalog
     * @param stores the stores of this server
     * @param removal deletes replays
     * @param opener opens replays for reading
     * @param activeAdapter descriptor of the adapter that plays replays on this server
     * @param metadataDecoder shared metadata decoder
     * @param executor runs the work on the catalog and the storage
     */
    public DefaultReplayService(
            ReplayRepository repository,
            ReplayStores stores,
            ReplayRemoval removal,
            ReplayOpener opener,
            Supplier<AdapterDescriptor> activeAdapter,
            MetadataDecoder metadataDecoder,
            Executor executor) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.stores = Objects.requireNonNull(stores, "stores");
        this.removal = Objects.requireNonNull(removal, "removal");
        this.opener = Objects.requireNonNull(opener, "opener");
        this.activeAdapter = Objects.requireNonNull(activeAdapter, "activeAdapter");
        this.metadataDecoder = Objects.requireNonNull(metadataDecoder, "metadataDecoder");
        this.executor = Objects.requireNonNull(executor, "executor");
    }

    @Override
    public CompletionStage<Optional<ReplayMetadata>> find(ReplayId replayId) {
        Objects.requireNonNull(replayId, "replayId");
        return Background.supply(executor, () -> repository.find(replayId).map(this::metadata));
    }

    @Override
    public CompletionStage<ReplayPage<ReplayMetadata>> query(ReplayQuery query) {
        return page(query, rows -> rows.stream().map(this::metadata).toList());
    }

    @Override
    public CompletionStage<ReplayPage<ReplaySummary>> querySummaries(ReplayQuery query) {
        return page(query, rows -> {
            Map<StoreId, ReplayStores.Whereabouts> located = stores.locate(
                    rows.stream().flatMap(row -> row.store().stream()).collect(Collectors.toSet()));
            return rows.stream().map(row -> summary(row, located)).toList();
        });
    }

    private <T> CompletionStage<ReplayPage<T>> page(
            ReplayQuery query, Function<List<ReplayRepository.ReplayRow>, List<T>> view) {
        Objects.requireNonNull(query, "query");
        return Background.supply(executor, () -> {
            ReplayPage<ReplayRepository.ReplayRow> page = repository.page(query);
            return new ReplayPage<>(
                    view.apply(page.items()), page.nextCursor(), page.totalCount());
        });
    }

    @Override
    public CompletionStage<List<String>> metadataValues(ReplayMetadataKey<String> key, int limit) {
        Objects.requireNonNull(key, "key");
        if (limit <= 0) {
            throw new IllegalArgumentException("limit must be positive");
        }
        return Background.supply(executor, () -> repository.metadataValues(key.key(), limit));
    }

    @Override
    public CompletionStage<RecordedReplay> open(ReplayId replayId) {
        Objects.requireNonNull(replayId, "replayId");
        return Background.supply(executor, replayId, () -> new ReadableReplay(opener.open(replayId), executor));
    }

    @Override
    public CompletionStage<Void> delete(ReplayId replayId) {
        Objects.requireNonNull(replayId, "replayId");
        return Background.supply(executor, () -> {
            removal.remove(replayId);
            return null;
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

    private ReplaySummary summary(
            ReplayRepository.ReplayRow row, Map<StoreId, ReplayStores.Whereabouts> located) {
        return new ReplaySummary(
                row.replayId(),
                row.title(),
                row.description(),
                row.status(),
                row.adapterId(),
                Duration.ofNanos(row.durationNanos()),
                row.createdAt(),
                row.startedAt(),
                row.totalBytes(),
                CompatibilityCheck.ofCatalog(row, located, activeAdapter.get()));
    }
}
