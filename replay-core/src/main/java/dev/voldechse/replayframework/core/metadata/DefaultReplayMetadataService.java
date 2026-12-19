package dev.voldechse.replayframework.core.metadata;

import dev.voldechse.replayframework.api.metadata.MetadataConflictException;
import dev.voldechse.replayframework.api.replay.ReplayNotFoundException;
import com.google.inject.Inject;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.metadata.MetadataMutation;
import dev.voldechse.replayframework.api.metadata.MetadataRevision;
import dev.voldechse.replayframework.api.metadata.MetadataRevisionOperation;
import dev.voldechse.replayframework.api.metadata.ReplayMetadata;
import dev.voldechse.replayframework.api.metadata.ReplayMetadataKey;
import dev.voldechse.replayframework.api.metadata.ReplayMetadataService;
import dev.voldechse.replayframework.api.metadata.UnknownMetadataValue;
import dev.voldechse.replayframework.core.port.MetadataRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import net.kyori.adventure.key.Key;
import org.bukkit.plugin.Plugin;

/**
 * Core implementation of the public typed metadata service.
 *
 * <p>The service owns mutation planning while the repository owns the atomic
 * database transaction. No persistence entity crosses this boundary.</p>
 */
public final class DefaultReplayMetadataService implements ReplayMetadataService {
    private final MetadataRepository repository;
    private final MetadataRegistry registry;
    private final MetadataDecoder decoder;

    /**
     * Creates a metadata service over the supplied internal repository port.
     *
     * @param repository internal metadata repository
     * @param registry runtime metadata definition registry
     */
    public DefaultReplayMetadataService(
            MetadataRepository repository,
            MetadataRegistry registry) {
        this(repository, registry, new MetadataDecoder(
                Objects.requireNonNull(registry, "registry")));
    }

    /**
     * Creates a metadata service with the shared metadata decoder.
     *
     * @param repository internal metadata repository
     * @param registry runtime metadata definition registry
     * @param decoder shared document decoder
     */
    @Inject
    public DefaultReplayMetadataService(
            MetadataRepository repository,
            MetadataRegistry registry,
            MetadataDecoder decoder) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.registry = Objects.requireNonNull(registry, "registry");
        this.decoder = Objects.requireNonNull(decoder, "decoder");
    }

    @Override
    public <T> void register(Plugin owner, ReplayMetadataKey<T> key) {
        registry.register(owner, key);
    }

    @Override
    public List<ReplayMetadataKey<?>> keys() {
        return registry.keys();
    }

    @Override
    public CompletionStage<ReplayMetadata> get(ReplayId replayId) {
        Objects.requireNonNull(replayId, "replayId");
        return repository.current(replayId)
                .thenApply(current -> requireCurrent(current, replayId));
    }

    @Override
    public CompletionStage<ReplayMetadata> apply(MetadataMutation mutation) {
        Objects.requireNonNull(mutation, "mutation");
        return repository.current(mutation.replayId())
                .thenCompose(current -> {
                    ReplayMetadata observed = requireCurrent(current, mutation.replayId());
                    if (observed.revision() != mutation.expectedRevision()) {
                        return CompletableFuture.failedFuture(new MetadataConflictException(
                                mutation.replayId(), mutation.expectedRevision(), observed.revision()));
                    }

                    ReplayMetadata next = buildNextSnapshot(mutation, observed);
                    if (sameSnapshot(observed, next)) {
                        return CompletableFuture.completedFuture(toPortSnapshot(observed));
                    }

                    MetadataRepository.MetadataWrite write = new MetadataRepository.MetadataWrite(
                            mutation.replayId(),
                            mutation.expectedRevision(),
                            toPortSnapshot(next),
                            operation(mutation),
                            Instant.now());
                    return repository.apply(write);
                })
                .thenApply(this::decodeSnapshot);
    }

    @Override
    public CompletionStage<List<MetadataRevision>> history(ReplayId replayId) {
        Objects.requireNonNull(replayId, "replayId");
        return repository.history(replayId).thenApply(rows -> {
            List<MetadataRevision> result = new ArrayList<>(rows.size());
            long expectedRevision = 1L;
            for (MetadataRepository.MetadataRevisionRow row : rows) {
                if (row.revision() != expectedRevision) {
                    throw new IllegalStateException(
                            "metadata history has a revision gap for " + replayId);
                }
                ReplayMetadata snapshot = decodeSnapshot(row.snapshot());
                if (snapshot.revision() != row.revision()) {
                    throw new IllegalStateException(
                            "metadata history snapshot revision mismatch for " + replayId);
                }
                result.add(new MetadataRevision(
                        row.revision(), row.timestamp(), row.operation(), snapshot));
                expectedRevision++;
            }
            return List.copyOf(result);
        });
    }

    private ReplayMetadata requireCurrent(
            Optional<MetadataRepository.MetadataSnapshot> current,
            ReplayId replayId) {
        return current
                .map(this::decodeSnapshot)
                .orElseThrow(() -> new ReplayNotFoundException(replayId));
    }

    private ReplayMetadata buildNextSnapshot(
            MetadataMutation mutation,
            ReplayMetadata current) {
        long nextRevision = mutation.expectedRevision() + 1L;
        if (mutation.replacement().isPresent()) {
            ReplayMetadata replacement = mutation.replacement().orElseThrow();
            validateValues(replacement.values());
            return new ReplayMetadata(
                    mutation.replayId(),
                    replacement.title(),
                    replacement.description(),
                    nextRevision,
                    replacement.values(),
                    replacement.unknownValues());
        }

        Map<Key, Object> values = new LinkedHashMap<>(current.values());
        Map<Key, UnknownMetadataValue> unknownValues =
                new LinkedHashMap<>(current.unknownValues());
        mutation.valuesToSet().forEach((key, value) -> {
            validateValue(key, value);
            values.put(key, value);
            unknownValues.remove(key);
        });
        mutation.rawValuesToSet().forEach((key, value) -> {
            if (registry.find(key).isPresent()) {
                throw new IllegalArgumentException(
                        "metadata key is registered; use a typed value: " + key.asString());
            }
            values.remove(key);
            unknownValues.put(key, new UnknownMetadataValue(key, value));
        });
        // Removing a key deliberately requires no registration: a stale key
        // from a plugin that is gone must be removable.
        for (Key key : mutation.valuesToRemove()) {
            values.remove(key);
            unknownValues.remove(key);
        }

        return new ReplayMetadata(
                mutation.replayId(),
                mutation.title().orElse(current.title()),
                mutation.description().orElse(current.description()),
                nextRevision,
                values,
                unknownValues);
    }

    private MetadataRepository.MetadataSnapshot toPortSnapshot(ReplayMetadata metadata) {
        return new MetadataRepository.MetadataSnapshot(
                metadata.replayId(),
                metadata.title(),
                metadata.description(),
                metadata.revision(),
                decoder.encode(metadata));
    }

    private ReplayMetadata decodeSnapshot(MetadataRepository.MetadataSnapshot snapshot) {
        return decoder.decode(
                snapshot.replayId(),
                snapshot.title(),
                snapshot.description(),
                snapshot.revision(),
                snapshot.values());
    }

    private void validateValues(Map<Key, Object> values) {
        values.forEach(this::validateValue);
    }

    private void validateValue(Key key, Object value) {
        MetadataRegistry.RegisteredKey<?> registered = registry.require(key);
        validateValue(registered, key, value);
    }

    private static void validateValue(
            MetadataRegistry.RegisteredKey<?> registered,
            Key key,
            Object value) {
        Objects.requireNonNull(value, "metadata value");
        if (!registered.definition().type().isInstance(value)) {
            throw new IllegalArgumentException(
                    "metadata value does not match key type: " + key.asString());
        }
    }

    private static boolean sameSnapshot(ReplayMetadata left, ReplayMetadata right) {
        return left.title().equals(right.title())
                && left.description().equals(right.description())
                && left.values().equals(right.values())
                && left.unknownValues().equals(right.unknownValues());
    }

    private static MetadataRevisionOperation operation(MetadataMutation mutation) {
        if (mutation.replacement().isPresent()) {
            return MetadataRevisionOperation.REPLACE;
        }
        if (mutation.title().isEmpty()
                && mutation.description().isEmpty()
                && mutation.valuesToSet().isEmpty()
                && mutation.rawValuesToSet().isEmpty()
                && !mutation.valuesToRemove().isEmpty()) {
            return MetadataRevisionOperation.REMOVE;
        }
        return MetadataRevisionOperation.SET;
    }
}
