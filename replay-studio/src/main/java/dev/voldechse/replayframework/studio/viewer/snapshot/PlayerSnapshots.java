package dev.voldechse.replayframework.studio.viewer.snapshot;

import com.google.gson.JsonObject;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.bukkit.entity.Player;

/**
 * Captures and restores a player through an ordered list of facets.
 *
 * <p>Restoring goes through every facet even when one fails, so a broken
 * area does not keep the others from coming back. The failures are returned;
 * the caller keeps the snapshot file when there are any.</p>
 */
public final class PlayerSnapshots {

    private final List<SnapshotFacet> facets;

    /**
     * @param facets the facets in restore order; ids must be unique
     */
    public PlayerSnapshots(List<SnapshotFacet> facets) {
        this.facets = List.copyOf(facets);
        if (this.facets.stream().map(SnapshotFacet::id).distinct().count() != this.facets.size()) {
            throw new IllegalArgumentException("Facet ids must be unique");
        }
    }

    /**
     * The facets of every area the Studio viewer changes.
     *
     * @param items the codec for inventory items
     * @return snapshots over the standard facets
     */
    public static PlayerSnapshots standard(ItemCodec items) {
        return new PlayerSnapshots(List.of(
                new StandardFacets.LocationFacet(),
                new StandardFacets.GameModeFacet(),
                new StandardFacets.InventoryFacet(items),
                new StandardFacets.VitalsFacet(),
                new StandardFacets.ExperienceFacet(),
                new StandardFacets.MovementFacet(),
                new StandardFacets.FlagsFacet(),
                new StandardFacets.EffectsFacet(),
                new StandardFacets.ScoreboardFacet()));
    }

    /**
     * Reads every facet of the player. Runs on the server thread.
     *
     * @param player the player before they are changed
     * @return the snapshot
     */
    public PlayerSnapshot capture(Player player) {
        Objects.requireNonNull(player, "player");
        Map<String, JsonObject> captured = new LinkedHashMap<>();
        for (SnapshotFacet facet : facets) {
            captured.put(facet.id(), facet.capture(player));
        }
        return new PlayerSnapshot(player.getUniqueId(), Instant.now(), captured);
    }

    /**
     * Puts every facet of the snapshot back. Runs on the server thread.
     * Facets missing in the snapshot are skipped.
     *
     * @param player the player to restore
     * @param snapshot the state to restore
     * @return the failures, one per facet that could not be restored
     */
    public List<Throwable> restore(Player player, PlayerSnapshot snapshot) {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(snapshot, "snapshot");
        List<Throwable> failures = new ArrayList<>();
        for (SnapshotFacet facet : facets) {
            JsonObject data = snapshot.facet(facet.id());
            if (data == null) {
                continue;
            }
            try {
                facet.restore(player, data);
            } catch (RuntimeException failure) {
                failures.add(new IllegalStateException(
                        "Could not restore " + facet.id() + ": " + failure.getMessage(), failure));
            }
        }
        return failures;
    }
}
