package dev.voldechse.replayframework.studio.ui;

import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.playback.PlaybackSession;
import dev.voldechse.replayframework.studio.viewer.ViewerLifecycle;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/** Opens a replay for a player: the viewer environment first, then the playback controls. */
public final class ReplayOpener implements AutoCloseable {
    private final JavaPlugin plugin;
    private final ViewerLifecycle environment;
    private final PlaybackHotbar hotbar;
    private final PlaybackStatusRenderer renderer;
    private final AtomicBoolean closed = new AtomicBoolean();

    public ReplayOpener(
            JavaPlugin plugin,
            ViewerLifecycle environment,
            PlaybackHotbar hotbar,
            PlaybackStatusRenderer renderer) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.environment = Objects.requireNonNull(environment, "environment");
        this.hotbar = Objects.requireNonNull(hotbar, "hotbar");
        this.renderer = Objects.requireNonNull(renderer, "renderer");
    }

    /** Opens a replay and installs the viewer UI once the environment accepted it. */
    public CompletionStage<PlaybackSession> open(Player player, ReplayId replayId) {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(replayId, "replayId");
        CompletableFuture<PlaybackSession> result = new CompletableFuture<>();
        onMain(() -> {
            if (closed.get() || !player.isOnline()) {
                result.completeExceptionally(new IllegalStateException("replay opener is closed"));
                return;
            }
            if (environment.isViewer(player.getUniqueId())) {
                result.completeExceptionally(new IllegalStateException(
                        "player already has an active replay viewer"));
                return;
            }
            player.closeInventory();
            player.closeDialog();
            try {
                plugin.getServer().getScheduler().runTask(plugin, () -> start(player, replayId, result));
            } catch (Throwable failure) {
                result.completeExceptionally(failure);
            }
        });
        return result;
    }

    private void start(Player player, ReplayId replayId, CompletableFuture<PlaybackSession> result) {
        if (closed.get() || !player.isOnline()) {
            result.completeExceptionally(new IllegalStateException("replay opener is closed"));
            return;
        }
        CompletionStage<PlaybackSession> openStage;
        try {
            openStage = environment.open(player, replayId);
        } catch (Throwable failure) {
            result.completeExceptionally(failure);
            return;
        }
        if (openStage == null) {
            result.completeExceptionally(new NullPointerException("viewer environment returned no stage"));
            return;
        }
        openStage.whenComplete((playback, failure) -> onMain(() -> {
            if (failure != null) {
                result.completeExceptionally(failure);
                return;
            }
            if (playback == null || !player.isOnline()) {
                if (environment.isViewer(player.getUniqueId())) {
                    environment.leave(player.getUniqueId());
                }
                result.completeExceptionally(new IllegalStateException(
                        "viewer environment returned no playback session"));
                return;
            }
            try {
                hotbar.install(player, playback);
                renderer.renderInitial(player, playback.snapshot());
                renderer.loadMarkers(player, playback.replayId());
                result.complete(playback);
            } catch (Throwable installFailure) {
                environment.leave(player.getUniqueId());
                result.completeExceptionally(installFailure);
            }
        }));
    }

    /** The markers of the replays the viewers watch. */
    public PlaybackMarkers markers() {
        return renderer.markers();
    }

    @Override
    public void close() {
        closed.set(true);
    }

    private void onMain(Runnable action) {
        if (Bukkit.isPrimaryThread()) {
            action.run();
        } else if (plugin.isEnabled()) {
            try {
                plugin.getServer().getScheduler().runTask(plugin, action);
            } catch (RuntimeException failure) {
                plugin.getLogger().log(Level.FINE, "Replay opener task rejected during shutdown");
            }
        }
    }
}
