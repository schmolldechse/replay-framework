package dev.voldechse.replayframework.studio.viewer.snapshot;

import dev.voldechse.replayframework.api.document.Codec;
import org.bukkit.entity.Player;

/**
 * One area of a player's state that the viewer environment changes and puts
 * back afterwards, such as the inventory or the vitals.
 *
 * <p>A facet captures its area as a value, usually a record, and its codec
 * turns the value into a document, so a snapshot can be written to disk
 * before the player is changed and read again after a crash. Capturing and
 * restoring run on the server thread.</p>
 *
 * @param <T> the captured value
 */
public interface SnapshotFacet<T> {

    /**
     * Names the facet in the snapshot file. It never changes once released.
     *
     * @return the facet's id, such as {@code inventory}
     */
    String id();

    /**
     * The shape of this facet in the snapshot file. Once released, it changes
     * only in ways that still read the files already written.
     *
     * @return the codec of the captured value
     */
    Codec<T> codec();

    /**
     * Reads this area of the player.
     *
     * @param player the player before the viewer environment changes them
     * @return the area
     */
    T capture(Player player);

    /**
     * Puts this area of the player back.
     *
     * @param player the player to restore
     * @param value what {@link #capture(Player)} returned, possibly read from disk
     */
    void restore(Player player, T value);
}
