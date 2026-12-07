package dev.voldechse.replayframework.studio.command.subcommand;

import java.util.LinkedHashSet;
import dev.voldechse.replayframework.api.recording.BlockPosition;
import io.papermc.paper.command.brigadier.argument.resolvers.PlayerProfileListResolver;
import io.papermc.paper.command.brigadier.argument.resolvers.BlockPositionResolver;
import io.papermc.paper.command.brigadier.argument.ArgumentTypes;
import dev.voldechse.replayframework.studio.command.argument.RecordingSessionArgument;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.voldechse.replayframework.studio.message.StudioArguments;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.minimessage.translation.Argument;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import dev.voldechse.replayframework.api.id.RecordingSessionId;
import dev.voldechse.replayframework.api.recording.CapturePolicy;
import dev.voldechse.replayframework.api.recording.CuboidRegion;
import dev.voldechse.replayframework.api.recording.RecordingRequest;
import dev.voldechse.replayframework.api.recording.RecordingScope;
import dev.voldechse.replayframework.api.recording.RecordingSession;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.studio.command.ReplayCommand;
import java.util.Collection;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import net.kyori.adventure.key.Key;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/** Implements recording start and stop commands for the Studio plugin. */
public final class ReplayRecordingCommands implements AutoCloseable {
    private final JavaPlugin plugin;
    private final Supplier<ReplayCommand.Context> contextSupplier;
    private final Map<RecordingSessionId, RecordingSession> activeSessions = new ConcurrentHashMap<>();
    private final RecordingSessionArgument sessions = new RecordingSessionArgument(this::activeSessions);

    public ReplayRecordingCommands(
            JavaPlugin plugin,
            Supplier<ReplayCommand.Context> contextSupplier) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.contextSupplier = Objects.requireNonNull(contextSupplier, "contextSupplier");
    }

    public LiteralArgumentBuilder<CommandSourceStack> build() {
        return Commands.literal("record")
                .then(buildStart())
                .then(Commands.literal("stop")
                        .requires(ReplayCommand.permission(ReplayCommand.RECORD_STOP_PERMISSION))
                        .then(Commands.argument("session", sessions)
                                .executes(this::executeStop)));
    }

    public Collection<RecordingSession> activeSessions() {
        activeSessions.entrySet().removeIf(entry -> {
            RecordingStatus status = entry.getValue().status();
            return status == RecordingStatus.AVAILABLE
                    || status == RecordingStatus.FAILED
                    || status == RecordingStatus.DELETING;
        });
        return Set.copyOf(activeSessions.values());
    }

    @Override
    public void close() {
        activeSessions.clear();
    }

    private LiteralArgumentBuilder<CommandSourceStack> buildStart() {
        LiteralArgumentBuilder<CommandSourceStack> start = Commands.literal("start")
                .requires(ReplayCommand.permission(ReplayCommand.RECORD_START_PERMISSION));
        RequiredArgumentBuilder<CommandSourceStack, String> title =
                Commands.argument("title", StringArgumentType.string());
        RequiredArgumentBuilder<CommandSourceStack, String> description =
                Commands.argument("description", StringArgumentType.string());
        description.executes(this::executeStart);
        addParticipantBranch(description);
        addWorldBranch(description);
        title.then(description);
        start.then(title);
        return start;
    }

    private void addWorldBranch(ArgumentBuilder<CommandSourceStack, ?> parent) {
        LiteralArgumentBuilder<CommandSourceStack> world = Commands.literal("world");
        RequiredArgumentBuilder<CommandSourceStack, World> worldName =
                Commands.argument("world", ArgumentTypes.world());
        worldName.executes(this::executeStart);
        addParticipantBranch(worldName);
        worldName.then(buildRegionBranch());
        world.then(worldName);
        parent.then(world);
    }

    private ArgumentBuilder<CommandSourceStack, ?> buildRegionBranch() {
        RequiredArgumentBuilder<CommandSourceStack, BlockPositionResolver> to =
                Commands.argument("to", ArgumentTypes.blockPosition());
        to.executes(this::executeStart);
        addParticipantBranch(to);
        return Commands.literal("region")
                .then(Commands.argument("from", ArgumentTypes.blockPosition()).then(to));
    }

    private void addParticipantBranch(ArgumentBuilder<CommandSourceStack, ?> parent) {
        parent.then(Commands.literal("participants")
                .then(Commands.argument("participants", ArgumentTypes.playerProfiles())
                        .executes(this::executeStart)));
    }

    private int executeStart(CommandContext<CommandSourceStack> command)
            throws CommandSyntaxException {
        ReplayCommand.Context runtime = ReplayCommand.requireContext(contextSupplier);
        RecordingRequest request;
        try {
            request = buildRequest(command, runtime.framework().defaults());
        } catch (IllegalArgumentException rejected) {
            throw ReplayCommand.syntax("replay-studio.common.input-invalid.error",
                    Argument.string("reason", rejected.getMessage()));
        }

        CommandSender sender = command.getSource().getSender();
        ReplayCommand.complete(
                plugin,
                sender,
                "replay-studio.recording.start-failed.error",
                runtime.framework().recordings().start(request),
                session -> {
                    activeSessions.put(session.id(), session);
                    sender.sendMessage(Component.translatable("replay-studio.recording.started.message",
                            StudioArguments.id("session", sender, session.id().value()),
                            StudioArguments.id("id", sender, session.replayId().value())));
                    if (sender instanceof org.bukkit.entity.Player) {
                        sender.sendMessage(Component.translatable("replay-studio.common.prefix.message").append(Component.translatable("replay-studio.recording.stop.button")
                                .clickEvent(ClickEvent.runCommand("/replay record stop " + session.id().value()))
                                .hoverEvent(HoverEvent.showText(Component.translatable("replay-studio.recording.stop.hover")))));
                    }
                });
        return 1;
    }

    private int executeStop(CommandContext<CommandSourceStack> command)
            throws CommandSyntaxException {
        ReplayCommand.Context runtime = ReplayCommand.requireContext(contextSupplier);
        RecordingSessionId sessionId = command.getArgument("session", RecordingSessionId.class);
                RecordingSession session = runtime.framework().recordings().active(sessionId).orElse(null);
        if (session == null) {
            throw ReplayCommand.syntax("replay-studio.recording.session-not-active.error",
                    Argument.string("session", String.valueOf(sessionId.value())));
        }

        CommandSender sender = command.getSource().getSender();
        ReplayCommand.complete(
                plugin,
                sender,
                "replay-studio.recording.stop-failed.error",
                session.stop(),
                terminal -> {
                    activeSessions.remove(sessionId);
                    sender.sendMessage(Component.translatable("replay-studio.recording.stopped.message",
                            Argument.component("status", Component.translatable(statusKey(terminal.status())))));
                });
        return 1;
    }

    private static String statusKey(RecordingStatus status) {
        return switch (status) {
            case INITIALIZING -> "replay-studio.recording.status-initializing.message";
            case RECORDING -> "replay-studio.recording.status-recording.message";
            case FINALIZING -> "replay-studio.recording.status-finalizing.message";
            case AVAILABLE -> "replay-studio.recording.status-available.message";
            case FAILED -> "replay-studio.recording.status-failed.message";
            case DELETING -> "replay-studio.recording.status-deleting.message";
        };
    }

    private RecordingRequest buildRequest(
            CommandContext<CommandSourceStack> command,
            dev.voldechse.replayframework.api.ReplayDefaults defaults) throws CommandSyntaxException {
        String title = StringArgumentType.getString(command, "title");
        String description = StringArgumentType.getString(command, "description");
        RecordingScope.Builder scope = RecordingScope.builder();

        World world = optional(command, "world", World.class);
        if (world != null) {
            scope.addWorld(world.getKey());
        }
        BlockPositionResolver from = optional(command, "from", BlockPositionResolver.class);
        if (from != null) {
            BlockPositionResolver to = command.getArgument("to", BlockPositionResolver.class);
            scope.addRegion(region(world.getKey(), from.resolve(command.getSource()), to.resolve(command.getSource())));
        }

        Set<UUID> participants = new LinkedHashSet<>();
        PlayerProfileListResolver profiles = optional(command, "participants", PlayerProfileListResolver.class);
        if (profiles != null) {
            profiles.resolve(command.getSource()).forEach(profile -> participants.add(profile.getId()));
        }
        return RecordingRequest.builder()
                .title(title)
                .description(description)
                .scope(scope.build())
                .capturePolicy(CapturePolicy.builder().build())
                .budget(defaults.recordingBudget())
                .options(defaults.recordingOptions())
                .participants(participants)
                .build();
    }

    private static CuboidRegion region(Key world, io.papermc.paper.math.BlockPosition from,
            io.papermc.paper.math.BlockPosition to) throws CommandSyntaxException {
        try {
            return new CuboidRegion(world,
                    new BlockPosition(from.blockX(), from.blockY(), from.blockZ()),
                    new BlockPosition(to.blockX(), to.blockY(), to.blockZ()));
        } catch (IllegalArgumentException reversed) {
            throw ReplayCommand.syntax("replay-studio.recording.region-bounds-reversed.error");
        }
    }

    private static <T> T optional(CommandContext<CommandSourceStack> command, String name, Class<T> type) {
        try {
            return command.getArgument(name, type);
        } catch (IllegalArgumentException absent) {
            return null;
        }
    }
}
