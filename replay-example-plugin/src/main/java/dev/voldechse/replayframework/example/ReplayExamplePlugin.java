package dev.voldechse.replayframework.example;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.tree.LiteralCommandNode;
import dev.voldechse.replayframework.api.ReplayFramework;
import dev.voldechse.replayframework.api.ReplayFrameworkProvider;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.metadata.ReplayMetadata;
import dev.voldechse.replayframework.api.playback.ObserverPlacement;
import dev.voldechse.replayframework.api.playback.PlaybackRequest;
import dev.voldechse.replayframework.api.playback.PlaybackSession;
import dev.voldechse.replayframework.api.query.ReplayQuery;
import dev.voldechse.replayframework.api.recording.CapturePolicy;
import dev.voldechse.replayframework.api.recording.RecordingRequest;
import dev.voldechse.replayframework.api.recording.RecordingScope;
import dev.voldechse.replayframework.api.recording.RecordingSession;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * The smallest useful integration of the Replay Framework: record yourself,
 * list replays and watch one, all from {@code /example}.
 *
 * <p>It shows the API calls only. Viewer worlds, inventories, controls and
 * menus are left out on purpose; Replay Studio is the full integration.</p>
 */
public final class ReplayExamplePlugin extends JavaPlugin implements Listener {

    private final Map<UUID, RecordingSession> recordings = new ConcurrentHashMap<>();
    private final Map<UUID, PlaybackSession> playbacks = new ConcurrentHashMap<>();

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS,
                event -> event.registrar().register(command(), "Replay Framework API example"));
    }

    @Override
    public void onDisable() {
        recordings.values().forEach(RecordingSession::stop);
        playbacks.values().forEach(PlaybackSession::close);
    }

    private LiteralCommandNode<CommandSourceStack> command() {
        return Commands.literal("example")
                .requires(source -> source.getSender() instanceof Player
                        && source.getSender().hasPermission("replayexample.use"))
                .then(Commands.literal("record").executes(this::record))
                .then(Commands.literal("stop").executes(this::stop))
                .then(Commands.literal("list").executes(this::list))
                .then(Commands.literal("play")
                        .then(Commands.argument("replay", StringArgumentType.word()).executes(this::play)))
                .then(Commands.literal("leave").executes(this::leave))
                .build();
    }

    /** Records every world the player visits until {@code /example stop}. */
    private int record(CommandContext<CommandSourceStack> context) {
        Player player = (Player) context.getSource().getSender();
        withFramework(player, framework -> {
            RecordingRequest request = RecordingRequest.builder()
                    .title(player.getName() + "'s recording")
                    .description("Recorded with /example record")
                    .scope(RecordingScope.builder().build())
                    .capturePolicy(CapturePolicy.builder().build())
                    .budget(framework.defaults().recordingBudget())
                    .options(framework.defaults().recordingOptions())
                    .participants(Set.of(player.getUniqueId()))
                    .build();
            whenDone(player, framework.recordings().start(request), session -> {
                recordings.put(player.getUniqueId(), session);
                tell(player, "Recording replay " + session.replayId().value());
            });
        });
        return 1;
    }

    private int stop(CommandContext<CommandSourceStack> context) {
        Player player = (Player) context.getSource().getSender();
        RecordingSession session = recordings.remove(player.getUniqueId());
        if (session == null) {
            tell(player, "You are not recording.");
            return 0;
        }
        whenDone(player, session.stop(), result -> tell(player, "Recording stopped: " + result.status()));
        return 1;
    }

    /** Lists the newest available replays. */
    private int list(CommandContext<CommandSourceStack> context) {
        Player player = (Player) context.getSource().getSender();
        withFramework(player, framework -> {
            ReplayQuery query = ReplayQuery.builder()
                    .status(RecordingStatus.AVAILABLE)
                    .orderBy(ReplayQuery.SortField.CREATED_AT, ReplayQuery.SortDirection.DESCENDING)
                    .build();
            whenDone(player, framework.replays().query(query), page -> {
                if (page.items().isEmpty()) {
                    tell(player, "No replays yet.");
                }
                for (ReplayMetadata replay : page.items()) {
                    tell(player, replay.replayId().value() + "  " + replay.title());
                }
            });
        });
        return 1;
    }

    /**
     * Plays a replay in the player's current world. A real integration moves
     * the viewer into a world of its own first and restores them afterwards.
     */
    private int play(CommandContext<CommandSourceStack> context) {
        Player player = (Player) context.getSource().getSender();
        ReplayId replay;
        try {
            replay = ReplayId.parse(StringArgumentType.getString(context, "replay"));
        } catch (IllegalArgumentException invalid) {
            tell(player, "Not a replay id.");
            return 0;
        }
        withFramework(player, framework -> {
            PlaybackRequest request = PlaybackRequest.builder()
                    .replay(replay)
                    .viewer(player)
                    .buffer(framework.defaults().playbackBufferOptions())
                    .observerPlacement(ObserverPlacement.automatic(player.getWorld()))
                    .build();
            whenDone(player, framework.playbacks().open(request), session -> {
                playbacks.put(player.getUniqueId(), session);
                session.play();
                tell(player, "Playing. Leave with /example leave.");
            });
        });
        return 1;
    }

    private int leave(CommandContext<CommandSourceStack> context) {
        Player player = (Player) context.getSource().getSender();
        PlaybackSession session = playbacks.remove(player.getUniqueId());
        if (session == null) {
            tell(player, "You are not watching a replay.");
            return 0;
        }
        whenDone(player, session.close(), snapshot -> tell(player, "Playback closed."));
        return 1;
    }

    /** Sessions must be closed when their player leaves the server. */
    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        PlaybackSession playback = playbacks.remove(event.getPlayer().getUniqueId());
        if (playback != null) {
            playback.close();
        }
        RecordingSession recording = recordings.remove(event.getPlayer().getUniqueId());
        if (recording != null) {
            recording.stop();
        }
    }

    /**
     * The runtime publishes the framework asynchronously, so it may be missing
     * for a moment after the server started.
     */
    private void withFramework(Player player, Consumer<ReplayFramework> action) {
        ReplayFramework framework = getServer().getServicesManager().load(ReplayFramework.class);
        if (framework == null) {
            try {
                framework = ReplayFrameworkProvider.get();
            } catch (IllegalStateException notReady) {
                tell(player, "The Replay Framework is still starting.");
                return;
            }
        }
        action.accept(framework);
    }

    /** API calls complete off the server thread; Bukkit work goes back onto it. */
    private <T> void whenDone(Player player, CompletionStage<T> stage, Consumer<T> onSuccess) {
        stage.whenComplete((result, failure) -> getServer().getScheduler().runTask(this, () -> {
            if (failure != null) {
                tell(player, "Failed: " + failure.getMessage());
            } else {
                onSuccess.accept(result);
            }
        }));
    }

    private static void tell(Player player, String message) {
        player.sendMessage(Component.text(message, NamedTextColor.GRAY));
    }
}
