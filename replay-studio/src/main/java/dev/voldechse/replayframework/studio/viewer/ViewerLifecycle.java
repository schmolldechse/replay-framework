package dev.voldechse.replayframework.studio.viewer;

import dev.voldechse.replayframework.api.ReplayDefaults;
import dev.voldechse.replayframework.api.event.ReplayEventPublisher;
import dev.voldechse.replayframework.api.failure.ReplayException;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.playback.ObserverPlacement;
import dev.voldechse.replayframework.api.playback.PlaybackEndReason;
import dev.voldechse.replayframework.api.playback.PlaybackRequest;
import dev.voldechse.replayframework.api.playback.PlaybackService;
import dev.voldechse.replayframework.api.playback.PlaybackSession;
import dev.voldechse.replayframework.api.replay.content.RecordedPlayer;
import dev.voldechse.replayframework.studio.resourcepack.StudioResourcePackService;
import dev.voldechse.replayframework.studio.viewer.snapshot.PlayerSnapshot;
import java.util.HashSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * The flow of one Studio viewer: reserve, resource pack, save, prepare, open,
 * and back again. It coordinates the parts and owns none of their details:
 * {@link ViewerRecovery} saves and restores the player, {@link ViewerProfile}
 * prepares them, {@link ViewerWorlds} owns the viewer worlds and
 * {@link ViewerProtectionListener} keeps them out of the live world.
 *
 * <p>Every way a playback ends leads back to one restore:</p>
 * <ul>
 *   <li>the viewer leaves the playback: the session is closed, then the player
 *       is restored;</li>
 *   <li>the viewer leaves the server: the player is restored synchronously in
 *       the quit event, before Paper saves them;</li>
 *   <li>the plugin is disabled: every viewer is restored synchronously in
 *       {@link #close()};</li>
 *   <li>the playback fails or someone else closes it: the framework's
 *       the session's {@code completion()} starts the restore.</li>
 * </ul>
 */
public final class ViewerLifecycle {

    /**
     * Immutable configuration for the Studio viewer environment.
     *
     * @param playbackGameMode game mode used while viewing
     * @param replayDefaults the server's defaults, from which playbacks are requested
     * @param allowedCommandRoots command roots that remain available
     * @param controlItemMatcher server-side control-item predicate
     */
    public record Configuration(
            GameMode playbackGameMode,
            ReplayDefaults replayDefaults,
            Set<String> allowedCommandRoots,
            ViewerProtectionListener.ControlItemMatcher controlItemMatcher) {

        /** Validates and defensively copies the mutable configuration values. */
        public Configuration {
            Objects.requireNonNull(playbackGameMode, "playbackGameMode");
            Objects.requireNonNull(replayDefaults, "replayDefaults");
            Objects.requireNonNull(allowedCommandRoots, "allowedCommandRoots");
            Set<String> normalizedRoots = new HashSet<>();
            for (String root : allowedCommandRoots) {
                Objects.requireNonNull(root, "allowedCommandRoots entry");
                if (root.isBlank()
                        || !root.equals(root.strip())
                        || root.indexOf('/') >= 0
                        || root.chars().anyMatch(Character::isWhitespace)) {
                    throw new IllegalArgumentException("Command roots must be non-empty names without whitespace or '/'");
                }
                normalizedRoots.add(root.toLowerCase(Locale.ROOT));
            }

            allowedCommandRoots = Set.copyOf(normalizedRoots);
            controlItemMatcher = controlItemMatcher == null ? item -> false : controlItemMatcher;
        }
    }

    private final JavaPlugin plugin;
    private final PlaybackService playbackService;
    private final StudioResourcePackService resourcePackService;
    private final ViewerRecovery recovery;
    private final Configuration configuration;
    private final ViewerProfile profile;
    private final ViewerWorlds worlds;
    private final ViewerSessionRegistry registry = new ViewerSessionRegistry();
    private final ViewerProtectionListener protectionListener;
    private final AtomicBoolean closing = new AtomicBoolean();

    /**
     * Creates the lifecycle and registers its listeners.
     *
     * @param plugin owning Studio plugin
     * @param playbackService public framework playback service
     * @param resourcePackService Studio resource-pack handshake service
     * @param recovery saves and restores viewers through their snapshot file
     * @param configuration viewer preparation configuration
     */
    public ViewerLifecycle(
            JavaPlugin plugin,
            PlaybackService playbackService,
            StudioResourcePackService resourcePackService,
            ViewerRecovery recovery,
            Configuration configuration) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.playbackService = Objects.requireNonNull(playbackService, "playbackService");
        this.resourcePackService = Objects.requireNonNull(resourcePackService, "resourcePackService");
        this.recovery = Objects.requireNonNull(recovery, "recovery");
        this.configuration = Objects.requireNonNull(configuration, "configuration");
        this.profile = new ViewerProfile(configuration.playbackGameMode());
        this.worlds = new ViewerWorlds(plugin.getServer(), plugin.getLogger());
        this.protectionListener = new ViewerProtectionListener(
                registry,
                configuration.allowedCommandRoots(),
                configuration.controlItemMatcher(),
                this::handleQuit);
        protectionListener.register(plugin.getServer().getPluginManager(), plugin);
    }

    /**
     * Opens one viewer after the configured resource-pack handshake succeeds.
     *
     * @param player Paper viewer
     * @param replayId replay to open
     * @return stage completed with the active playback session
     */
    public CompletionStage<PlaybackSession> open(Player player, ReplayId replayId) {
        if (player == null) {
            return failed(new NullPointerException("player"));
        }
        if (replayId == null) {
            return failed(new NullPointerException("replayId"));
        }

        return onMain(() -> {
            if (closing.get()) {
                throw new IllegalStateException("Viewer environment is closing");
            }
            if (!player.isOnline()) {
                throw new IllegalStateException("Viewer is offline");
            }
            return registry.reserve(player, replayId);
        }).thenCompose(entry -> {
            CompletionStage<StudioResourcePackService.HandshakeResult> packStage;
            try {
                packStage = resourcePackService.request(entry.player());
            } catch (Throwable failure) {
                return failOpen(entry, failure);
            }
            if (packStage == null) {
                return failOpen(entry, new NullPointerException("resourcePackService.request returned null"));
            }
            return packStage
                    .thenCompose(ignored -> onMain(() -> prepareAndStart(entry)))
                    .thenCompose(Function.identity())
                    .handle((session, failure) -> failure == null
                            ? CompletableFuture.completedFuture(session)
                            : failOpen(entry, unwrap(failure)))
                    .thenCompose(Function.identity());
        });
    }

    /**
     * Leaves the viewer represented by the supplied player.
     *
     * @param player viewer to leave
     * @return stage completed after close and restore
     */
    public CompletionStage<Void> leave(Player player) {
        if (player == null) {
            return failed(new NullPointerException("player"));
        }
        return onMain(player::getUniqueId).thenCompose(this::leave);
    }

    /**
     * Leaves a viewer by UUID. The operation is idempotent.
     *
     * @param viewerId viewer UUID
     * @return stage completed after close and restore
     */
    public CompletionStage<Void> leave(UUID viewerId) {
        if (viewerId == null) {
            return failed(new NullPointerException("viewerId"));
        }
        return onMain(() -> registry.find(viewerId)
                        .map(entry -> restoreEntry(entry,
                                new CancellationException("Viewer left the Studio environment")))
                        .orElseGet(() -> CompletableFuture.completedFuture(null)))
                .thenCompose(Function.identity());
    }

    /**
     * Returns the active playback session of a viewer, if one exists.
     *
     * @param viewerId viewer UUID
     * @return active playback session
     */
    public Optional<PlaybackSession> playback(UUID viewerId) {
        return registry.find(viewerId).map(ViewerSessionRegistry.ViewerSession::playback);
    }

    /**
     * Moves a viewer to a recorded player. When the player is in another
     * recorded world, the playback switches to that world and this moves the
     * viewer to a viewer world of its dimension while the playback holds back
     * the frames of both worlds.
     *
     * @param viewerId viewer UUID
     * @param target the recorded player to go to
     * @return stage completed once the viewer arrived
     */
    public CompletionStage<Void> goTo(UUID viewerId, RecordedPlayer target) {
        if (viewerId == null || target == null) {
            return failed(new NullPointerException(viewerId == null ? "viewerId" : "target"));
        }
        RecordedPlayer.Location location = target.location().orElse(null);
        if (location == null) {
            return failed(new IllegalStateException(target.name() + " is not in the replay right now"));
        }
        return onMain(() -> {
            ViewerSessionRegistry.ViewerSession entry = registry.find(viewerId)
                    .filter(candidate -> candidate.playback() != null)
                    .orElseThrow(() -> new IllegalStateException("Viewer has no active playback"));
            PlaybackSession session = entry.playback();
            if (location.world().equals(session.scene().world())) {
                return teleport(entry.player(), entry.player().getWorld(), location);
            }
            return session.switchWorld(location.world(), recorded -> onMain(
                            () -> teleport(entry.player(), worlds.forDimension(viewerId, recorded), location))
                    .thenCompose(Function.identity()))
                    .thenApply(ignored -> (Void) null);
        }).thenCompose(Function.identity());
    }

    private CompletionStage<Void> teleport(Player player, World world, RecordedPlayer.Location location) {
        Location destination = new Location(
                world, location.x(), location.y(), location.z(), location.yaw(), location.pitch());
        return player.teleportAsync(destination, PlayerTeleportEvent.TeleportCause.PLUGIN)
                .thenCompose(arrived -> Boolean.TRUE.equals(arrived)
                        ? CompletableFuture.<Void>completedFuture(null)
                        : failed(new IllegalStateException("Viewer teleport was rejected")));
    }

    /**
     * Returns whether the UUID is reserved by this Studio environment.
     *
     * @param viewerId viewer UUID
     * @return true while the lifecycle entry exists
     */
    public boolean isViewer(UUID viewerId) {
        return registry.find(viewerId).isPresent();
    }

    /**
     * Stops new opens and restores every viewer synchronously. Called from
     * the plugin's {@code onDisable} on the server thread: no task runs after
     * disabling, and Paper saves the players afterwards.
     */
    public void close() {
        if (!closing.compareAndSet(false, true)) {
            return;
        }
        for (ViewerSessionRegistry.ViewerSession entry : registry.snapshot()) {
            restoreNow(entry, new CancellationException("Viewer environment closed"));
        }
        protectionListener.unregister();
    }

    private CompletionStage<PlaybackSession> prepareAndStart(ViewerSessionRegistry.ViewerSession entry) {
        if (closing.get()) {
            throw new CancellationException("Viewer environment is closing");
        }
        Player player = entry.player();
        if (!player.isOnline()) {
            throw new IllegalStateException("Viewer went offline before preparation");
        }
        // The file is written before anything about the player changes.
        PlayerSnapshot snapshot = recovery.save(player);
        registry.attachSnapshot(entry, snapshot);
        worlds.reserve(entry.viewerId(), entry.replayId());
        if (!registry.transition(
                entry,
                ViewerSessionRegistry.State.PACK_PENDING,
                ViewerSessionRegistry.State.PREPARING)) {
            throw new IllegalStateException("Viewer was no longer pending preparation");
        }

        profile.apply(player);

        if (!registry.transition(
                entry,
                ViewerSessionRegistry.State.PREPARING,
                ViewerSessionRegistry.State.PLAYBACK_OPENING)) {
            throw new IllegalStateException("Viewer preparation state changed unexpectedly");
        }

        PlaybackRequest request = PlaybackRequest.builder(configuration.replayDefaults())
                .replay(entry.replayId())
                .viewer(player)
                // The playback names the recorded world it starts in; the viewer
                // world is created in that dimension, not guessed before.
                .observerPlacement(ObserverPlacement.automatic(
                        recorded -> onMain(() -> worlds.forDimension(entry.viewerId(), recorded))))
                .build();
        CompletionStage<PlaybackSession> openStage = playbackService.open(request);
        if (openStage == null) {
            throw new NullPointerException("playbackService.open returned null");
        }
        registry.attachPlaybackOpen(entry, openStage);
        openStage.whenComplete((session, failure) -> {
            onMain(() -> {
                handlePlaybackOpened(entry, session, failure);
                return null;
            }).whenComplete((ignored, callbackFailure) -> {
                if (callbackFailure != null && registry.isRegistered(entry)) {
                    failOpen(entry, unwrap(callbackFailure));
                }
            });
        });
        return entry.openResult();
    }

    private void handlePlaybackOpened(
            ViewerSessionRegistry.ViewerSession entry,
            PlaybackSession session,
            Throwable failure) {
        if (!registry.isRegistered(entry)) {
            if (failure == null && session != null) {
                closeSession(entry, session);
            }
            return;
        }
        if (failure != null) {
            failOpen(entry, unwrap(failure));
            return;
        }
        if (session == null) {
            failOpen(entry, new NullPointerException("playbackService.open completed with null"));
            return;
        }

        if (entry.state() == ViewerSessionRegistry.State.PLAYBACK_OPENING
                && registry.transition(
                        entry,
                        ViewerSessionRegistry.State.PLAYBACK_OPENING,
                        ViewerSessionRegistry.State.ACTIVE)) {
            try {
                registry.attachPlayback(entry, session);
                // Also reports a playback that ended on its own; see onPlaybackCompleted.
                session.completion().thenAccept(this::onPlaybackCompleted);
                session.play();
                entry.openResult().complete(session);
            } catch (Throwable attachFailure) {
                failOpen(entry, attachFailure);
            }
            return;
        }
        if (entry.state() == ViewerSessionRegistry.State.RESTORING) {
            entry.openResult().completeExceptionally(
                    new CancellationException("Viewer restore started before playback opened"));
            return;
        }
        failOpen(entry, new IllegalStateException("Playback completed outside its opening state"));
    }

    /**
     * A playback ended without this lifecycle closing it: the viewer left the
     * server, the framework stopped, playback failed, or somebody deleted the
     * replay. For the first two the framework calls this synchronously on the
     * server thread, before Paper saves the player, so the player is restored
     * right here.
     */
    private void onPlaybackCompleted(ReplayEventPublisher.PlaybackCompleted completed) {
        Optional<ViewerSessionRegistry.ViewerSession> found = registry.find(completed.viewerId())
                .filter(entry -> entry.playback() == null
                        || entry.playback().id().equals(completed.sessionId()));
        if (found.isEmpty()) {
            return;
        }
        ViewerSessionRegistry.ViewerSession entry = found.get();
        Throwable cause = completed.reason() == PlaybackEndReason.FAILED
                ? new IllegalStateException("Playback failed: " + completed.failureCode().orElseThrow())
                : new CancellationException("Playback ended: " + completed.reason());
        if (completed.reason().deliveredSynchronously() && plugin.getServer().isPrimaryThread()) {
            restoreNow(entry, cause);
        } else {
            CompletionStage<Void> restored = onMain(() -> restoreEntry(entry, cause)).thenCompose(Function.identity());
            if (completed.reason() == PlaybackEndReason.REPLAY_DELETED) {
                // Nobody asked the viewer; without a word it would look like a mistake.
                restored.thenRun(() -> entry.player().sendMessage(
                        Component.translatable("replay-studio.playback.replay-deleted.message")));
            }
        }
    }

    /** The viewer leaves the server; runs inside the quit event. */
    private void handleQuit(Player player) {
        registry.find(player.getUniqueId()).ifPresent(entry ->
                restoreNow(entry, new CancellationException("Viewer left the server")));
    }

    private CompletionStage<PlaybackSession> failOpen(
            ViewerSessionRegistry.ViewerSession entry,
            Throwable failure) {
        Throwable cause = unwrap(failure);
        return restoreEntry(entry, cause)
                .thenCompose(ignored -> failed(cause));
    }

    /**
     * Closes the playback first, then restores the player on the server
     * thread. For leaving the playback and for failures while opening.
     */
    private CompletionStage<Void> restoreEntry(
            ViewerSessionRegistry.ViewerSession entry,
            Throwable terminalFailure) {
        if (!registry.isRegistered(entry)) {
            return CompletableFuture.completedFuture(null);
        }
        if (!registry.beginRestoreOwner(entry)) {
            return entry.restoreStage();
        }
        invalidatePack(entry);
        return closePlayback(entry)
                .thenCompose(ignored -> onMain(() -> {
                    restorePlayer(entry);
                    finishRestore(entry, terminalFailure);
                    return (Void) null;
                }));
    }

    /**
     * Restores the player in this tick and closes the playback afterwards.
     * For the quit event and plugin shutdown, where a later task comes too
     * late. Runs on the server thread.
     */
    private void restoreNow(ViewerSessionRegistry.ViewerSession entry, Throwable terminalFailure) {
        if (!registry.isRegistered(entry)) {
            return;
        }
        registry.beginRestoreOwner(entry); // a restore already waiting for close is overtaken
        invalidatePack(entry);
        restorePlayer(entry);
        closePlayback(entry);
        finishRestore(entry, terminalFailure);
    }

    /** Puts the player back and deletes the viewer worlds; once per entry. */
    private void restorePlayer(ViewerSessionRegistry.ViewerSession entry) {
        if (!entry.markPlayerRestored()) {
            return;
        }
        PlayerSnapshot snapshot = entry.snapshot();
        Player player = entry.player();
        if (snapshot != null) {
            if (player.isOnline()) {
                recovery.restore(player, snapshot);
            } else {
                plugin.getLogger().warning(player.getName()
                        + " went offline before the restore; restored on the next join");
            }
        }
        worlds.delete(entry.viewerId());
    }

    private void invalidatePack(ViewerSessionRegistry.ViewerSession entry) {
        try {
            resourcePackService.invalidate(entry.player());
        } catch (Throwable failure) {
            logFailure("resource-pack invalidation", entry, failure);
        }
    }

    private CompletionStage<Void> closePlayback(ViewerSessionRegistry.ViewerSession entry) {
        PlaybackSession playback = entry.playback();
        if (playback != null) {
            return closeSession(entry, playback);
        }
        CompletionStage<PlaybackSession> pendingOpen = entry.playbackOpen();
        if (pendingOpen == null) {
            return CompletableFuture.completedFuture(null);
        }
        return pendingOpen
                .handle((session, failure) -> failure != null || session == null
                        ? CompletableFuture.<Void>completedFuture(null)
                        : closeSession(entry, session))
                .thenCompose(Function.identity());
    }

    private CompletionStage<Void> closeSession(
            ViewerSessionRegistry.ViewerSession entry,
            PlaybackSession playback) {
        CompletionStage<?> closeStage;
        try {
            closeStage = Objects.requireNonNull(playback.close(), "PlaybackSession.close returned null");
        } catch (Throwable failure) {
            closeStage = failed(failure);
        }
        return closeStage.handle((ignored, failure) -> {
            if (failure != null) {
                logFailure("playback close", entry, unwrap(failure));
            }
            return null;
        });
    }

    private void finishRestore(
            ViewerSessionRegistry.ViewerSession entry,
            Throwable terminalFailure) {
        // A failure the framework reports for a pending open reaches whoever asked
        // through openResult, and the command boundary decides what to log.
        boolean handedOn = unwrap(terminalFailure) instanceof ReplayException && !entry.openResult().isDone();
        if (terminalFailure != null && !handedOn
                && !(unwrap(terminalFailure) instanceof CancellationException)) {
            logFailure("viewer lifecycle", entry, unwrap(terminalFailure));
        }
        if (!entry.openResult().isDone()) {
            entry.openResult().completeExceptionally(unwrap(terminalFailure));
        }
        registry.removeIfSame(entry);
        entry.completeRestore();
    }

    private void logFailure(
            String operation,
            ViewerSessionRegistry.ViewerSession entry,
            Throwable failure) {
        Throwable cause = unwrap(failure);
        plugin.getLogger().log(
                Level.WARNING,
                "Studio viewer operation '" + operation
                        + "' failed for viewer " + entry.viewerId()
                        + " and replay " + entry.replayId()
                        + " (" + cause.getClass().getSimpleName() + ")",
                cause);
    }

    private <T> CompletionStage<T> onMain(Supplier<T> action) {
        Objects.requireNonNull(action, "action");
        CompletableFuture<T> result = new CompletableFuture<>();
        Runnable invoke = () -> {
            try {
                result.complete(action.get());
            } catch (Throwable failure) {
                result.completeExceptionally(failure);
            }
        };
        try {
            if (plugin.getServer().isPrimaryThread()) {
                invoke.run();
            } else {
                plugin.getServer().getScheduler().runTask(plugin, invoke);
            }
        } catch (Throwable failure) {
            result.completeExceptionally(failure);
        }
        return result;
    }

    private static Throwable unwrap(Throwable failure) {
        Throwable current = failure;
        while ((current instanceof CompletionException || current instanceof ExecutionException)
                && current.getCause() != null) {
            current = current.getCause();
        }
        return current;
    }

    private static <T> CompletionStage<T> failed(Throwable failure) {
        CompletableFuture<T> result = new CompletableFuture<>();
        result.completeExceptionally(failure);
        return result;
    }
}
