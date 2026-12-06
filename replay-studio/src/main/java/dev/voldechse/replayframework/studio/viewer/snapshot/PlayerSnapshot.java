package dev.voldechse.replayframework.studio.viewer.snapshot;

import com.google.gson.JsonObject;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * The state of a player before they entered a playback, one JSON object per
 * {@link SnapshotFacet}.
 *
 * @param playerId the player
 * @param capturedAt when the state was read
 * @param facets the captured areas by facet id
 */
public record PlayerSnapshot(UUID playerId, Instant capturedAt, Map<String, JsonObject> facets) {

    /** Validates and copies the facets; the JSON objects are copied deeply. */
    public PlayerSnapshot {
        Objects.requireNonNull(playerId, "playerId");
        Objects.requireNonNull(capturedAt, "capturedAt");
        Objects.requireNonNull(facets, "facets");
        Map<String, JsonObject> copy = new LinkedHashMap<>();
        facets.forEach((id, data) -> copy.put(
                Objects.requireNonNull(id, "facet id"),
                Objects.requireNonNull(data, "facet data").deepCopy()));
        facets = java.util.Collections.unmodifiableMap(copy);
    }

    /**
     * Returns a copy of one facet's data.
     *
     * @param id the facet id
     * @return the data, or {@code null} when the snapshot has none for it
     */
    public JsonObject facet(String id) {
        JsonObject data = facets.get(id);
        return data == null ? null : data.deepCopy();
    }
}
