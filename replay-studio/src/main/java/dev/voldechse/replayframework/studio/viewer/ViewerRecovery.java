package dev.voldechse.replayframework.studio.viewer;

import dev.voldechse.replayframework.studio.viewer.snapshot.PlayerSnapshot;
import dev.voldechse.replayframework.studio.viewer.snapshot.PlayerSnapshots;
import dev.voldechse.replayframework.studio.viewer.snapshot.SnapshotStore;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.Plugin;

/**
 * Saves a player before playback and brings them back afterwards, through
 * the snapshot file.
 *
 * <p>The file is written before the player is changed and deleted only after
 * every facet was restored. A player who still has a file when they join, or
 * when the plugin starts, was not restored (a crash, or a facet that failed)
 * and is restored then.</p>
 */
public final class ViewerRecovery implements Listener {

    private final SnapshotStore store;
    private final PlayerSnapshots snapshots;
    private final Logger logger;

    /**
     * @param store the snapshot files
     * @param snapshots the facets
     * @param logger the plugin's logger
     */
    public ViewerRecovery(SnapshotStore store, PlayerSnapshots snapshots, Logger logger) {
        this.store = Objects.requireNonNull(store, "store");
        this.snapshots = Objects.requireNonNull(snapshots, "snapshots");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    /**
     * Registers the join listener, restores every online player with a
     * snapshot file and deletes viewer worlds left behind by a crash. Runs on
     * the server thread.
     *
     * @param plugin the owning plugin
     */
    public void start(Plugin plugin) {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            recover(player);
        }
        new ViewerWorlds(plugin.getServer(), logger).deleteLeftovers();
    }

    /** Unregisters the join listener. */
    public void stop() {
        HandlerList.unregisterAll(this);
    }

    /**
     * Restores a player who joins with a snapshot file left behind.
     *
     * @param event the join
     */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        recover(event.getPlayer());
    }

    /**
     * Captures a player and writes the file, before they are changed.
     *
     * @param player the player
     * @return the snapshot
     * @throws IllegalStateException when the player still has a snapshot that
     *         was not restored, or the file cannot be written
     */
    PlayerSnapshot save(Player player) {
        if (store.exists(player.getUniqueId())) {
            throw new IllegalStateException("The previous state of " + player.getName()
                    + " was not restored yet");
        }
        PlayerSnapshot snapshot = snapshots.capture(player);
        try {
            store.write(snapshot);
        } catch (IOException failure) {
            throw new UncheckedIOException("Could not save the state of " + player.getName(), failure);
        }
        return snapshot;
    }

    /**
     * Restores a player and deletes the file when every facet came back.
     * When a facet fails, the file stays and the player is restored again on
     * the next join.
     *
     * @param player the player, online
     * @param snapshot the state to restore
     * @return whether every facet was restored
     */
    boolean restore(Player player, PlayerSnapshot snapshot) {
        List<Throwable> failures = snapshots.restore(player, snapshot);
        if (!failures.isEmpty()) {
            for (Throwable failure : failures) {
                logger.log(Level.WARNING, "Restoring " + player.getName() + " after playback: "
                        + failure.getMessage() + "; retried on the next join", failure);
            }
            return false;
        }
        try {
            store.delete(player.getUniqueId());
        } catch (IOException failure) {
            logger.log(Level.WARNING, "Could not delete the snapshot of " + player.getName()
                    + "; the player is restored again on the next join", failure);
        }
        return true;
    }

    /**
     * Restores a player from a snapshot file, if there is one.
     *
     * @param player the player, online
     * @return whether a snapshot was found and fully restored
     */
    boolean recover(Player player) {
        Optional<PlayerSnapshot> snapshot;
        try {
            snapshot = store.read(player.getUniqueId());
        } catch (IOException failure) {
            logger.log(Level.WARNING, "The snapshot of " + player.getName()
                    + " cannot be read; it stays in place", failure);
            return false;
        }
        if (snapshot.isEmpty()) {
            return false;
        }
        logger.info("Restoring " + player.getName() + " from a playback that did not end cleanly");
        return restore(player, snapshot.get());
    }
}
