package dev.voldechse.replayframework.studio.viewer;

import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import java.util.function.Function;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.plugin.Plugin;

/**
 * Where viewers are and how they move. Only its viewer can be in a viewer world, and whoever leaves
 * theirs stops watching. The world is empty on the server, because the ground of the replay exists
 * only for the client of the viewer.
 */
final class ViewerWorldListener implements Listener {

    private final Plugin plugin;
    private final ViewerSessionRegistry registry;
    private final ViewerWorlds worlds;
    private final Function<Player, CompletionStage<Void>> leave;

    /** @param leave ends the playback of a viewer and restores them */
    ViewerWorldListener(
            Plugin plugin,
            ViewerSessionRegistry registry,
            ViewerWorlds worlds,
            Function<Player, CompletionStage<Void>> leave) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.registry = Objects.requireNonNull(registry, "registry");
        this.worlds = Objects.requireNonNull(worlds, "worlds");
        this.leave = Objects.requireNonNull(leave, "leave");
    }

    /**
     * Ends the playback when a teleport leads out of the replay. The restored player arrives at its
     * destination, or where they were before if that is the viewer world of somebody else.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        Player player = event.getPlayer();
        UUID playerId = player.getUniqueId();
        World world = event.getTo().getWorld();
        if (worlds.owns(playerId, world)) {
            return;
        }
        boolean foreign = ViewerWorlds.isViewerWorld(world);
        boolean leaves = registry.isWatching(playerId) && worlds.owns(playerId, event.getFrom().getWorld());
        if (foreign || leaves) {
            event.setCancelled(true);
        }
        if (leaves) {
            Location destination = event.getTo().clone();
            afterThisEvent(() -> leave.apply(player).thenRun(() -> {
                if (!foreign && player.isOnline()) {
                    player.teleportAsync(destination, event.getCause());
                }
            }));
        }
    }

    /** A viewer can fly in every game mode. The server would kick them for standing on the replay. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onGameModeChange(PlayerGameModeChangeEvent event) {
        Player player = event.getPlayer();
        if (registry.isWatching(player.getUniqueId())) {
            afterThisEvent(() -> {
                if (registry.isWatching(player.getUniqueId())) {
                    player.setAllowFlight(true);
                }
            });
        }
    }

    /** Lets a viewer fly who fell out of the replay, for example because it jumped to another moment. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onVoid(EntityDamageEvent event) {
        if (event.getCause() == EntityDamageEvent.DamageCause.VOID
                && event.getEntity() instanceof Player player
                && registry.isWatching(player.getUniqueId())) {
            player.setAllowFlight(true);
            player.setFlying(true);
        }
    }

    private void afterThisEvent(Runnable action) {
        plugin.getServer().getScheduler().runTask(plugin, action);
    }
}
