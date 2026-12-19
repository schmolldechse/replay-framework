package dev.voldechse.replayframework.studio.command.subcommand;

import dev.voldechse.replayframework.studio.command.argument.PlaybackSpeedArgument;
import dev.voldechse.replayframework.studio.command.argument.DurationArgument;
import dev.voldechse.replayframework.studio.message.StudioArguments;
import net.kyori.adventure.text.minimessage.translation.Argument;
import net.kyori.adventure.text.Component;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.playback.PlaybackSession;
import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.studio.command.ReplayCommand;
import dev.voldechse.replayframework.studio.command.argument.ReplayIdArgument;
import dev.voldechse.replayframework.studio.ui.PlaybackMarkers;
import dev.voldechse.replayframework.studio.ui.ReplayOpener;
import dev.voldechse.replayframework.studio.viewer.ViewerLifecycle;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.List;
import java.util.function.Supplier;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/** Implements playback opening and controls for one Studio viewer. */
public final class ReplayPlaybackCommands {
    private final JavaPlugin plugin;
    private final Supplier<ReplayCommand.Context> contextSupplier;
    private final ReplayIdArgument replays;
    private final Supplier<Optional<ReplayOpener>> openerSupplier;

    public ReplayPlaybackCommands(
            JavaPlugin plugin,
            Supplier<ReplayCommand.Context> contextSupplier,
            ReplayIdArgument replays) {
        this(plugin, contextSupplier, replays, Optional::empty);
    }

    public ReplayPlaybackCommands(
            JavaPlugin plugin,
            Supplier<ReplayCommand.Context> contextSupplier,
            ReplayIdArgument replays,
            Supplier<Optional<ReplayOpener>> openerSupplier) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.contextSupplier = Objects.requireNonNull(contextSupplier, "contextSupplier");
        this.replays = Objects.requireNonNull(replays, "replays");
        this.openerSupplier = Objects.requireNonNull(openerSupplier, "openerSupplier");
    }

    public List<LiteralArgumentBuilder<CommandSourceStack>> buildNodes() {
        return List.of(
                Commands.literal("play")
                .requires(ReplayCommand.permission(ReplayCommand.PLAY_PERMISSION))
                .then(Commands.argument("replay", replays)
                        .executes(this::executeOpen)),
                Commands.literal("pause")
                        .requires(ReplayCommand.permission(ReplayCommand.CONTROL_PERMISSION))
                        .executes(this::executePause),
                Commands.literal("resume")
                        .requires(ReplayCommand.permission(ReplayCommand.CONTROL_PERMISSION))
                        .executes(this::executeResume),
                Commands.literal("restart")
                        .requires(ReplayCommand.permission(ReplayCommand.CONTROL_PERMISSION))
                        .executes(this::executeRestart),
                Commands.literal("seek")
                        .requires(ReplayCommand.permission(ReplayCommand.CONTROL_PERMISSION))
                        .then(Commands.argument("time", DurationArgument.position())
                                .executes(this::executeSeek)),
                Commands.literal("marker")
                        .requires(ReplayCommand.permission(ReplayCommand.CONTROL_PERMISSION))
                        .then(Commands.argument("number", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1))
                                .suggests(this::suggestMarkers)
                                .executes(this::executeMarker)),
                Commands.literal("forward")
                        .requires(ReplayCommand.permission(ReplayCommand.CONTROL_PERMISSION))
                        .then(Commands.argument("duration", DurationArgument.length())
                                .executes(this::executeForward)),
                Commands.literal("rewind")
                        .requires(ReplayCommand.permission(ReplayCommand.CONTROL_PERMISSION))
                        .then(Commands.argument("duration", DurationArgument.length())
                                .executes(this::executeRewind)),
                Commands.literal("speed")
                        .requires(ReplayCommand.permission(ReplayCommand.CONTROL_PERMISSION))
                        .then(Commands.argument("speed", new PlaybackSpeedArgument())
                                .executes(this::executeSpeed)),
                Commands.literal("leave")
                        .requires(ReplayCommand.permission(ReplayCommand.CONTROL_PERMISSION))
                        .executes(this::executeLeave));
    }

    private int executeOpen(CommandContext<CommandSourceStack> command)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ReplayCommand.Context runtime = ReplayCommand.requireContext(contextSupplier);
        ViewerLifecycle environment = requireEnvironment(runtime);
        Player player = ReplayCommand.requirePlayer(command.getSource());
        ReplayId replayId = command.getArgument("replay", ReplayId.class);
        CommandSender sender = command.getSource().getSender();
        Optional<ReplayOpener> opener = Optional.ofNullable(openerSupplier.get())
                .orElse(Optional.empty());
        ReplayCommand.complete(
                plugin,
                sender,
                "replay-studio.playback.open-failed.error",
                opener.map(value -> value.open(player, replayId))
                        .orElseGet(() -> environment.open(player, replayId)),
                session -> sender.sendMessage(Component.translatable("replay-studio.playback.replay-opened.message",
                        StudioArguments.id("id", sender, session.replayId().value()))));
        return 1;
    }

    private int executePause(CommandContext<CommandSourceStack> command)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        PlaybackSession session = activeSession(command);
        CommandSender sender = command.getSource().getSender();
        try {
            session.pause();
            sender.sendMessage(Component.translatable("replay-studio.playback.paused.message"));
        } catch (RuntimeException failure) {
            ReplayCommand.reportFailure(plugin, sender, "replay-studio.playback.control-command-failed.error", failure);
        }
        return 1;
    }

    private int executeResume(CommandContext<CommandSourceStack> command)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        PlaybackSession session = activeSession(command);
        CommandSender sender = command.getSource().getSender();
        try {
            session.play();
            sender.sendMessage(Component.translatable("replay-studio.playback.resumed.message"));
        } catch (RuntimeException failure) {
            ReplayCommand.reportFailure(plugin, sender, "replay-studio.playback.control-command-failed.error", failure);
        }
        return 1;
    }

    private int executeRestart(CommandContext<CommandSourceStack> command)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        PlaybackSession session = activeSession(command);
        completeSnapshot(command.getSource().getSender(), "replay-studio.playback.restarted.message", session.restart());
        return 1;
    }

    private int executeSeek(CommandContext<CommandSourceStack> command)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        PlaybackSession session = activeSession(command);
        Duration position = command.getArgument("time", Duration.class);
        completeSnapshot(
                command.getSource().getSender(),
                "replay-studio.playback.position-changed.message",
                session.seekTo(position));
        return 1;
    }

    private List<PlaybackMarkers.Tick> markersOf(java.util.UUID viewerId) {
        return openerSupplier.get().map(opener -> opener.markers().get(viewerId)).orElse(List.of());
    }

    private java.util.concurrent.CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> suggestMarkers(
            CommandContext<CommandSourceStack> command,
            com.mojang.brigadier.suggestion.SuggestionsBuilder builder) {
        if (command.getSource().getSender() instanceof Player player) {
            List<PlaybackMarkers.Tick> markers = markersOf(player.getUniqueId());
            for (int index = 0; index < markers.size(); index++) {
                PlaybackMarkers.Tick tick = markers.get(index);
                long seconds = tick.marker().at().toSeconds();
                builder.suggest(index + 1, io.papermc.paper.command.brigadier.MessageComponentSerializer.message()
                        .serialize(Component.text(String.format(java.util.Locale.ROOT, "%d:%02d  %s",
                                seconds / 60, seconds % 60, tick.marker().type().asString()))));
            }
        }
        return builder.buildFuture();
    }

    private int executeMarker(CommandContext<CommandSourceStack> command)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        PlaybackSession session = activeSession(command);
        Player player = ReplayCommand.requirePlayer(command.getSource());
        int number = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(command, "number");
        List<PlaybackMarkers.Tick> markers = markersOf(player.getUniqueId());
        if (number > markers.size()) {
            throw ReplayCommand.syntax("replay-studio.playback.marker-unknown.error",
                    Argument.string("number", String.valueOf(number)),
                    Argument.string("count", String.valueOf(markers.size())));
        }
        completeSnapshot(
                command.getSource().getSender(),
                "replay-studio.playback.position-changed.message",
                session.seekTo(markers.get(number - 1).marker().at()));
        return 1;
    }

    private int executeForward(CommandContext<CommandSourceStack> command)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        return executeRelative(command, false);
    }

    private int executeRewind(CommandContext<CommandSourceStack> command)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        return executeRelative(command, true);
    }

    private int executeRelative(
            CommandContext<CommandSourceStack> command,
            boolean rewind) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        PlaybackSession session = activeSession(command);
        Duration duration = command.getArgument("duration", Duration.class);
        if (rewind) {
            duration = duration.negated();
        }
        completeSnapshot(
                command.getSource().getSender(),
                "replay-studio.playback.position-changed.message",
                session.seekBy(duration));
        return 1;
    }

    private int executeSpeed(CommandContext<CommandSourceStack> command)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        PlaybackSession session = activeSession(command);
        PlaybackSpeed speed = command.getArgument("speed", PlaybackSpeed.class);
        CommandSender sender = command.getSource().getSender();
        try {
            session.speed(speed);
            sender.sendMessage(Component.translatable("replay-studio.playback.speed-changed.message",
                    Argument.string("speed", String.valueOf(speed.multiplier()))));
        } catch (RuntimeException failure) {
            ReplayCommand.reportFailure(plugin, sender, "replay-studio.playback.control-command-failed.error", failure);
        }
        return 1;
    }

    private int executeLeave(CommandContext<CommandSourceStack> command)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ReplayCommand.Context runtime = ReplayCommand.requireContext(contextSupplier);
        ViewerLifecycle environment = requireEnvironment(runtime);
        Player player = ReplayCommand.requirePlayer(command.getSource());
        ReplayCommand.complete(
                plugin,
                command.getSource().getSender(),
                "replay-studio.playback.leave-failed.error",
                environment.leave(player),
                ignored -> command.getSource().getSender().sendMessage(Component.translatable("replay-studio.playback.replay-left.message")));
        return 1;
    }

    private PlaybackSession activeSession(CommandContext<CommandSourceStack> command)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ReplayCommand.Context runtime = ReplayCommand.requireContext(contextSupplier);
        ViewerLifecycle environment = requireEnvironment(runtime);
        Player player = ReplayCommand.requirePlayer(command.getSource());
        Optional<PlaybackSession> session = environment.playback(player.getUniqueId());
        if (session.isEmpty()) {
            throw ReplayCommand.syntax("replay-studio.playback.none-active.error");
        }
        return session.get();
    }

    private static ViewerLifecycle requireEnvironment(ReplayCommand.Context runtime)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        return runtime.viewerEnvironment()
                .orElseThrow(() -> ReplayCommand.syntax(
                        "replay-studio.playback.viewer-unavailable.error"));
    }

    private void completeSnapshot(
            CommandSender sender,
            String done,
            java.util.concurrent.CompletionStage<?> stage) {
        ReplayCommand.complete(plugin, sender, "replay-studio.playback.control-command-failed.error", stage,
                ignored -> sender.sendMessage(Component.translatable(done)));
    }
}
