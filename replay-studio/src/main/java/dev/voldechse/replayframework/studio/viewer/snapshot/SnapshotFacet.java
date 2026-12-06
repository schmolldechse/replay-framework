package dev.voldechse.replayframework.studio.viewer.snapshot;

import com.google.gson.JsonObject;
import org.bukkit.entity.Player;

/**
 * One area of a player's state that the viewer environment changes and puts
 * back afterwards, such as the inventory or the vitals.
 *
 * <p>A facet turns its area into JSON, so a snapshot can be written to disk
 * before the player is changed and read again after a crash. Both methods
 * run on the server thread.</p>
 */
public interface SnapshotFacet {

    /**
     * Names the facet in the snapshot file. It never changes once released.
     *
     * @return the facet's id, such as {@code inventory}
     */
    String id();

    /**
     * Reads this area of the player.
     *
     * @param player the player before the viewer environment changes them
     * @return the area as JSON
     */
    JsonObject capture(Player player);

    /**
     * Puts this area of the player back.
     *
     * @param player the player to restore
     * @param data what {@link #capture(Player)} returned, possibly read from disk
     */
    void restore(Player player, JsonObject data);
}
