package dev.voldechse.replayframework.core.recording.publication;

import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.marker.Marker;
import dev.voldechse.replayframework.api.marker.ReplayMarkers;
import dev.voldechse.replayframework.api.metadata.MetadataConflictException;
import dev.voldechse.replayframework.api.metadata.MetadataMutation;
import dev.voldechse.replayframework.api.metadata.ReplayMetadata;
import dev.voldechse.replayframework.api.metadata.ReplayMetadataService;
import dev.voldechse.replayframework.core.async.Background;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Writes the markers of a recording as one metadata revision; writing them again changes nothing. */
public final class MetadataMarkerWriter implements ReplayFinalizer.MarkerWriter {
    private static final int ATTEMPTS = 3;

    private final ReplayMetadataService metadata;

    public MetadataMarkerWriter(ReplayMetadataService metadata) {
        this.metadata = Objects.requireNonNull(metadata, "metadata");
    }

    @Override
    public void write(ReplayId replayId, List<Marker> markers) throws IOException {
        if (markers.isEmpty()) {
            return;
        }
        for (int attempt = 1; ; attempt++) {
            ReplayMetadata current = Background.await(metadata.get(replayId));
            try {
                Background.await(metadata.apply(MetadataMutation.builder(replayId)
                        .expectedRevision(current.revision())
                        .put(ReplayMarkers.KEY, ReplayMarkers.normalize(merged(current, markers)))
                        .build()));
                return;
            } catch (MetadataConflictException changedMeanwhile) {
                if (attempt == ATTEMPTS) {
                    throw changedMeanwhile;
                }
            }
        }
    }

    /** Adds what is not stored yet: a marker that is was written by an earlier attempt. */
    private static List<Marker> merged(ReplayMetadata current, List<Marker> markers) {
        List<Marker> merged = new ArrayList<>(current.value(ReplayMarkers.KEY).orElse(List.of()));
        Set<Marker> stored = Set.copyOf(merged);
        markers.stream().filter(marker -> !stored.contains(marker)).forEach(merged::add);
        return merged;
    }
}
