package dev.voldechse.replayframework.studio.ui;

import dev.voldechse.replayframework.studio.message.Messages;
import dev.voldechse.replayframework.api.id.PlaybackSessionId;
import dev.voldechse.replayframework.api.playback.PlaybackSession;
import dev.voldechse.replayframework.api.playback.PlaybackSnapshot;
import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.api.playback.PlaybackStatus;
import dev.voldechse.replayframework.studio.viewer.ViewerLifecycle;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

/** Installs and controls the Studio playback hotbar for active viewers. */
public final class PlaybackHotbar implements AutoCloseable {
    private final JavaPlugin plugin;
    private final ViewerLifecycle environment;
    private final StudioItemModels models;
    private final RecordedPlayerMenu playerMenu;
    private final Map<UUID, PlaybackSessionId> activeSessions = new ConcurrentHashMap<>();
    private final AtomicBoolean closed = new AtomicBoolean();

    public PlaybackHotbar(
            JavaPlugin plugin,
            ViewerLifecycle environment,
            StudioItemModels models,
            RecordedPlayerMenu playerMenu) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.environment = Objects.requireNonNull(environment, "environment");
        this.models = Objects.requireNonNull(models, "models");
        this.playerMenu = Objects.requireNonNull(playerMenu, "playerMenu");
    }

    /** Installs the configured controls for one newly opened playback session. */
    public void install(Player player, PlaybackSession session) {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(session, "session");
        onMain(() -> {
            if (closed.get() || !player.isOnline() || !environment.isViewer(player.getUniqueId())) {
                return;
            }
            activeSessions.put(player.getUniqueId(), session.id());
            render(player, session.snapshot());
        });
    }

    /** Refreshes controls only when the snapshot belongs to the active session. */
    public void refresh(UUID viewerId, PlaybackSnapshot snapshot) {
        if (viewerId == null || snapshot == null) {
            return;
        }
        onMain(() -> {
            if (closed.get()) {
                return;
            }
            Player player = Bukkit.getPlayer(viewerId);
            PlaybackSession session = environment.playback(viewerId).orElse(null);
            if (player == null || !player.isOnline() || session == null
                    || !session.id().equals(activeSessions.get(viewerId))) {
                return;
            }
            render(player, snapshot);
        });
    }

    /** Handles one already validated Studio control item. */
    void handle(Player player, StudioItemModels.HotbarAction action) {
        if (player == null || action == null) {
            return;
        }
        onMain(() -> {
            if (closed.get() || !player.isOnline() || !environment.isViewer(player.getUniqueId())) {
                return;
            }
            UUID viewerId = player.getUniqueId();
            PlaybackSession session = environment.playback(viewerId).orElse(null);
            if (session == null || !session.id().equals(activeSessions.get(viewerId))) {
                return;
            }
            PlaybackSnapshot snapshot = session.snapshot();
            if (!allowed(snapshot.status(), action)) {
                return;
            }
            try {
                switch (action) {
                    case TOGGLE_PLAY -> {
                        if (snapshot.status() == PlaybackStatus.PLAYING
                                || snapshot.status() == PlaybackStatus.BUFFERING) {
                            session.pause();
                        } else if (snapshot.status() == PlaybackStatus.PAUSED) {
                            session.play();
                        }
                        render(player, session.snapshot());
                    }
                    case REWIND -> seek(player, session, Duration.ofSeconds(-models.hotbar().rewindSeconds()));
                    case FORWARD -> seek(player, session, Duration.ofSeconds(models.hotbar().forwardSeconds()));
                    case RESTART -> complete(player, session, session.restart());
                    case SPEED_CYCLE -> session.speed(nextSpeed(snapshot.speed()));
                    case PLAYERS -> playerMenu.open(player, session);
                    case LEAVE -> environment.leave(viewerId).whenComplete((ignored, failure) -> onMain(() -> {
                        if (failure != null) {
                            Messages.error(player, "studio.playback.close_failed");
                        }
                        clear(viewerId);
                    }));
                }
                if (action == StudioItemModels.HotbarAction.SPEED_CYCLE) {
                    render(player, session.snapshot());
                }
            } catch (Throwable failure) {
                reportFailure(player, failure);
            }
        });
    }

    /** Clears only recognized temporary Studio controls for one viewer. */
    public void clear(UUID viewerId) {
        if (viewerId == null) {
            return;
        }
        onMain(() -> {
            activeSessions.remove(viewerId);
            Player player = Bukkit.getPlayer(viewerId);
            if (player == null) {
                return;
            }
            for (StudioItemModels.ItemDefinition definition : models.hotbar().items()) {
                ItemStack item = player.getInventory().getItem(definition.slot());
                if (models.controlAction(item).filter(definition.action()::equals).isPresent()) {
                    player.getInventory().setItem(definition.slot(), null);
                }
            }
        });
    }

    /** Returns whether a player currently owns a session bound to a hotbar. */
    boolean owns(UUID viewerId) {
        return viewerId != null && activeSessions.containsKey(viewerId);
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        for (UUID viewerId : List.copyOf(activeSessions.keySet())) {
            activeSessions.remove(viewerId);
        }
    }

    private void seek(Player player, PlaybackSession session, Duration delta) {
        try {
            complete(player, session, session.seekBy(delta));
        } catch (Throwable failure) {
            reportFailure(player, failure);
        }
    }

    private void complete(Player player, PlaybackSession session, CompletionStage<PlaybackSnapshot> stage) {
        if (stage == null) {
            reportFailure(player, new NullPointerException("playback operation returned no stage"));
            return;
        }
        stage.whenComplete((snapshot, failure) -> onMain(() -> {
            if (failure != null) {
                reportFailure(player, failure);
            } else if (snapshot != null) {
                refresh(player.getUniqueId(), snapshot);
            }
        }));
    }

    private static boolean allowed(PlaybackStatus status, StudioItemModels.HotbarAction action) {
        if (status == PlaybackStatus.PREPARING
                || status == PlaybackStatus.FAILED
                || status == PlaybackStatus.CLOSED) {
            return false;
        }
        if (status == PlaybackStatus.BUFFERING) {
            return action == StudioItemModels.HotbarAction.TOGGLE_PLAY
                    || action == StudioItemModels.HotbarAction.PLAYERS
                    || action == StudioItemModels.HotbarAction.LEAVE;
        }
        return status != PlaybackStatus.ENDED
                || action == StudioItemModels.HotbarAction.RESTART
                || action == StudioItemModels.HotbarAction.PLAYERS
                || action == StudioItemModels.HotbarAction.LEAVE;
    }

    private static PlaybackSpeed nextSpeed(PlaybackSpeed current) {
        PlaybackSpeed[] speeds = PlaybackSpeed.values();
        return speeds[(current.ordinal() + 1) % speeds.length];
    }

    private void render(Player player, PlaybackSnapshot snapshot) {
        boolean playing = snapshot.status() == PlaybackStatus.PLAYING;
        for (StudioItemModels.ItemDefinition definition : models.hotbar().items()) {
            Component name = Messages.render(player, displayName(definition.action(), snapshot));
            ItemStack item = models.controlItem(
                    definition.action(), playing, snapshot.speed(), name, List.of());
            player.getInventory().setItem(definition.slot(), item);
        }
    }

    private Component displayName(
            StudioItemModels.HotbarAction action, PlaybackSnapshot snapshot) {
        return switch (action) {
            case TOGGLE_PLAY -> Messages.text(snapshot.status() == PlaybackStatus.PLAYING
                    ? "studio.hotbar.pause" : "studio.hotbar.play");
            case REWIND -> Messages.text("studio.hotbar.rewind",
                    Messages.arg("seconds", models.hotbar().rewindSeconds()));
            case FORWARD -> Messages.text("studio.hotbar.forward",
                    Messages.arg("seconds", models.hotbar().forwardSeconds()));
            case RESTART -> Messages.text("studio.hotbar.restart");
            case SPEED_CYCLE -> Messages.text("studio.hotbar.speed",
                    Messages.arg("speed", snapshot.speed().multiplier()));
            case PLAYERS -> Messages.text("studio.hotbar.players");
            case LEAVE -> Messages.text("studio.hotbar.leave");
        };
    }

    private void reportFailure(Player player, Throwable failure) {
        plugin.getLogger().log(Level.WARNING, "Playback hotbar operation failed: "
                + failure.getClass().getSimpleName());
        if (player.isOnline()) {
            Messages.error(player, "studio.playback.control_failed");
        }
    }

    private void onMain(Runnable action) {
        if (Bukkit.isPrimaryThread()) {
            action.run();
        } else if (!closed.get() && plugin.isEnabled()) {
            try {
                plugin.getServer().getScheduler().runTask(plugin, action);
            } catch (RuntimeException failure) {
                plugin.getLogger().log(Level.FINE, "Playback hotbar task rejected during shutdown");
            }
        }
    }
}
