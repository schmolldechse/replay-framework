package dev.voldechse.replayframework.studio.viewer.snapshot;

import dev.voldechse.replayframework.api.document.DocumentException;
import dev.voldechse.replayframework.api.document.node.Document;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.bukkit.entity.Player;

/**
 * Captures and restores a player through an ordered list of facets.
 *
 * <p>Restoring first reads every facet from the snapshot, then puts back the
 * ones that could be read, each even when another fails, so a broken area
 * does not keep the others from coming back. The failures are returned; the
 * caller keeps the snapshot file when there are any.</p>
 */
public final class PlayerSnapshots {

    private final List<SnapshotFacet<?>> facets;

    /**
     * @param facets the facets in restore order; ids must be unique
     */
    public PlayerSnapshots(List<? extends SnapshotFacet<?>> facets) {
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
        Map<String, Document> captured = new LinkedHashMap<>();
        for (SnapshotFacet<?> facet : facets) {
            captured.put(facet.id(), capture(facet, player));
        }
        return new PlayerSnapshot(player.getUniqueId(), Instant.now(), captured);
    }

    private static <T> Document capture(SnapshotFacet<T> facet, Player player) {
        if (!(facet.codec().encode(facet.capture(player)) instanceof Document document)) {
            throw new IllegalStateException("Facet " + facet.id() + " must capture an object");
        }
        return document;
    }

    /**
     * Puts every facet of the snapshot back. Runs on the server thread.
     * Facets missing in the snapshot are skipped.
     *
     * @param player the player to restore
     * @param snapshot the state to restore
     * @return the failures, one per facet that could not be read or restored
     */
    public List<Throwable> restore(Player player, PlayerSnapshot snapshot) {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(snapshot, "snapshot");
        List<Throwable> failures = new ArrayList<>();
        List<Read<?>> read = new ArrayList<>();
        for (SnapshotFacet<?> facet : facets) {
            Optional<Document> data = snapshot.facet(facet.id());
            if (data.isEmpty()) {
                continue;
            }
            try {
                read.add(Read.of(facet, data.get()));
            } catch (DocumentException unreadable) {
                failures.add(new IllegalStateException(
                        "Could not read " + facet.id() + ": " + unreadable.getMessage(), unreadable));
            }
        }
        for (Read<?> facet : read) {
            try {
                facet.restore(player);
            } catch (RuntimeException failure) {
                failures.add(new IllegalStateException(
                        "Could not restore " + facet.facet().id() + ": " + failure.getMessage(), failure));
            }
        }
        return failures;
    }

    /** A facet with its value read from the snapshot, ready to be restored. */
    private record Read<T>(SnapshotFacet<T> facet, T value) {

        static <T> Read<T> of(SnapshotFacet<T> facet, Document data) {
            return new Read<>(facet, facet.codec().decode(data));
        }

        void restore(Player player) {
            facet.restore(player, value);
        }
    }
}
