package dev.voldechse.replayframework.studio.viewer.snapshot;

import dev.voldechse.replayframework.api.document.codec.reflect.DocumentName;
import dev.voldechse.replayframework.api.document.node.Document;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * The state of a player before they entered a playback, one document per
 * {@link SnapshotFacet}. The documents are decoded by their facets only when
 * restoring, so a snapshot keeps facets this version does not know.
 *
 * @param playerId the player
 * @param capturedAt when the state was read
 * @param facets the captured areas by facet id, in capture order
 */
public record PlayerSnapshot(
        @DocumentName("player") UUID playerId,
        Instant capturedAt,
        Map<String, Document> facets) {

    /** Validates and copies the facets, keeping their order. */
    public PlayerSnapshot {
        Objects.requireNonNull(playerId, "playerId");
        Objects.requireNonNull(capturedAt, "capturedAt");
        Objects.requireNonNull(facets, "facets");
        Map<String, Document> copy = new LinkedHashMap<>();
        facets.forEach((id, data) -> copy.put(
                Objects.requireNonNull(id, "facet id"),
                Objects.requireNonNull(data, "facet data")));
        facets = Collections.unmodifiableMap(copy);
    }

    /**
     * @param id the facet id
     * @return the facet's data, or empty when the snapshot has none for it
     */
    public Optional<Document> facet(String id) {
        return Optional.ofNullable(facets.get(id));
    }
}
