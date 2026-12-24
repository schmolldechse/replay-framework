package dev.voldechse.replayframework.runtime.listener;

import dev.voldechse.replayframework.core.playback.PlaybackRuntimeLifecycle;
import java.util.Objects;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

/**
 * Ends the playback of a viewer who leaves the server. Paper fires the quit
 * event on the server thread while the player is still online and saves the
 * player only afterwards, so integrations that react to the completion can
 * restore the player in time. A kick also ends in a quit event.
 */
public final class ViewerDisconnectListener implements Listener {

    private final PlaybackRuntimeLifecycle playback;

    public ViewerDisconnectListener(PlaybackRuntimeLifecycle playback) {
        this.playback = Objects.requireNonNull(playback, "playback");
    }

    /**
     * Runs first, so other quit handlers already see the playback ended.
     *
     * @param event the quit
     */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent event) {
        playback.viewerDisconnected(event.getPlayer().getUniqueId());
    }

    public void unregister() {
        HandlerList.unregisterAll(this);
    }
}
