package dev.voldechse.replayframework.core.recording;

import dev.voldechse.replayframework.api.metadata.MetadataConflictException;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.marker.Marker;
import dev.voldechse.replayframework.api.marker.ReplayMarkers;
import dev.voldechse.replayframework.api.metadata.MetadataMutation;
import dev.voldechse.replayframework.api.metadata.ReplayMetadataService;
import dev.voldechse.replayframework.core.port.MetadataRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;

/** Writes the markers of a recording as one metadata revision; writing them again changes nothing. */
final class MetadataMarkerWriter implements ReplayFinalizer.MarkerWriter {
    private static final int ATTEMPTS = 3;

    private final ReplayMetadataService metadata;

    MetadataMarkerWriter(ReplayMetadataService metadata) {
        this.metadata = Objects.requireNonNull(metadata, "metadata");
    }

    @Override
    public CompletionStage<Void> write(ReplayId replayId, List<Marker> markers) {
        if (markers.isEmpty()) {
            return CompletableFuture.completedFuture(null);
        }
        return attempt(replayId, markers, ATTEMPTS);
    }

    private CompletionStage<Void> attempt(ReplayId replayId, List<Marker> markers, int remaining) {
        return metadata.get(replayId)
                .thenCompose(current -> {
                    List<Marker> merged = new ArrayList<>(current.value(ReplayMarkers.KEY).orElse(List.of()));
                    // A marker that is already stored was written by an earlier attempt.
                    java.util.Set<Marker> stored = java.util.Set.copyOf(merged);
                    for (Marker marker : markers) {
                        if (!stored.contains(marker)) {
                            merged.add(marker);
                        }
                    }
                    return metadata.apply(MetadataMutation.builder(replayId)
                            .expectedRevision(current.revision())
                            .put(ReplayMarkers.KEY, ReplayMarkers.normalize(merged))
                            .build());
                })
                .<Void>thenApply(ignored -> null)
                .handle((ignored, failure) -> {
                    if (failure == null) {
                        return CompletableFuture.<Void>completedFuture(null);
                    }
                    Throwable cause = failure instanceof CompletionException && failure.getCause() != null
                            ? failure.getCause() : failure;
                    if (cause instanceof MetadataConflictException && remaining > 1) {
                        return attempt(replayId, markers, remaining - 1).toCompletableFuture();
                    }
                    return CompletableFuture.<Void>failedFuture(cause);
                })
                .thenCompose(stage -> stage);
    }
}
