package dev.voldechse.replayframework.runtime.listener;

import dev.voldechse.replayframework.core.ownership.Owned;
import java.util.List;
import java.util.Objects;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.plugin.Plugin;

/**
 * Releases what a disabled plugin registered. Paper announces the disabling
 * before the plugin's own cleanup runs, so the release happens on the next
 * tick: a plugin can still write its metadata and hear events while it
 * disables.
 */
public final class PluginOwnershipListener implements Listener {

    private final Plugin runtime;
    private final List<Owned> owned;

    public PluginOwnershipListener(Plugin runtime, List<Owned> owned) {
        this.runtime = Objects.requireNonNull(runtime, "runtime");
        this.owned = List.copyOf(owned);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPluginDisable(PluginDisableEvent event) {
        Plugin disabled = event.getPlugin();
        // The runtime drops everything with itself and can no longer schedule.
        if (disabled == runtime) {
            return;
        }
        owned.forEach(holder -> holder.retire(disabled));
        runtime.getServer().getScheduler().runTask(runtime, () -> owned.forEach(Owned::purge));
    }

    public void unregister() {
        HandlerList.unregisterAll(this);
    }
}
