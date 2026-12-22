package dev.voldechse.replayframework.core.recording.publication;

import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.node.Node;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.marker.Marker;
import dev.voldechse.replayframework.api.marker.ReplayMarkers;
import dev.voldechse.replayframework.core.metadata.MetadataValues;
import dev.voldechse.replayframework.core.port.MetadataRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Writes the markers of a recording into its metadata. They are part of what
 * the recording leaves, so they make no revision; writing them again changes
 * nothing.
 */
public final class MetadataMarkerWriter implements ReplayFinalizer.MarkerWriter {
    private static final String KEY = ReplayMarkers.KEY.key().asString();

    private final MetadataRepository metadata;

    public MetadataMarkerWriter(MetadataRepository metadata) {
        this.metadata = Objects.requireNonNull(metadata, "metadata");
    }

    @Override
    public void write(ReplayId replayId, List<Marker> markers) {
        if (!markers.isEmpty()) {
            metadata.record(replayId, values -> with(values, markers));
        }
    }

    /** Adds what is not stored yet: a marker that is was written by an earlier attempt. */
    private static Document with(Document values, List<Marker> markers) {
        List<Marker> merged = new ArrayList<>(stored(values.node(KEY)));
        Set<Marker> known = Set.copyOf(merged);
        List<Marker> added = markers.stream().filter(marker -> !known.contains(marker)).toList();
        if (added.isEmpty()) {
            return values;
        }
        merged.addAll(added);
        return values.with(KEY, MetadataValues.encode(ReplayMarkers.KEY, ReplayMarkers.normalize(merged)));
    }

    /** The stored markers; none when somebody stored a value there that is no list of markers. */
    @SuppressWarnings("unchecked")
    private static List<Marker> stored(Optional<Node> value) {
        try {
            return value.map(node -> (List<Marker>) MetadataValues.decode(ReplayMarkers.KEY, node)).orElse(List.of());
        } catch (IllegalArgumentException unreadable) {
            return List.of();
        }
    }
}
