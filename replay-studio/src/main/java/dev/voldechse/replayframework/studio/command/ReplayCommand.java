package dev.voldechse.replayframework.studio.command;

import dev.voldechse.replayframework.studio.command.argument.MetadataKeyArgument;
import dev.voldechse.replayframework.studio.command.argument.ReplayIdArgument;
import net.kyori.adventure.text.minimessage.translation.Argument;
import net.kyori.adventure.text.ComponentLike;
import io.papermc.paper.command.brigadier.MessageComponentSerializer;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import com.mojang.brigadier.tree.LiteralCommandNode;
import dev.voldechse.replayframework.api.ReplayFramework;
import dev.voldechse.replayframework.api.metadata.ReplayMetadataKey;
import dev.voldechse.replayframework.studio.command.subcommand.ReplayDebugCommand;
import dev.voldechse.replayframework.studio.command.subcommand.ReplayDeleteCommand;
import dev.voldechse.replayframework.studio.command.subcommand.ReplayInfoCommand;
import dev.voldechse.replayframework.studio.command.subcommand.ReplayEditCommands;
import dev.voldechse.replayframework.studio.command.subcommand.ReplayInspectCommands;
import dev.voldechse.replayframework.studio.command.subcommand.ReplayListCommand;
import dev.voldechse.replayframework.studio.command.subcommand.ReplayMetadataCommands;
import dev.voldechse.replayframework.studio.command.subcommand.ReplayPlaybackCommands;
import dev.voldechse.replayframework.studio.command.subcommand.ReplayRecordingCommands;
import dev.voldechse.replayframework.studio.command.subcommand.ReplayReportCommands;
import dev.voldechse.replayframework.studio.diagnostics.DiagnosticsAuditLog;
import dev.voldechse.replayframework.studio.ui.ReplayBrowser;
import dev.voldechse.replayframework.studio.viewer.ViewerLifecycle;
import dev.voldechse.replayframework.studio.resourcepack.StudioResourcePackService;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.Listener;
import org.bukkit.plugin.java.JavaPlugin;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;

/**
 * Composes the Studio command tree and provides the shared command boundary.
 */
public final class ReplayCommand implements AutoCloseable {
    public static final String ROOT = "replay";

    public static final String LIST_PERMISSION = "replay.command.list";
    public static final String INFO_PERMISSION = "replay.command.info";
    public static final String PLAY_PERMISSION = "replay.command.play";
    public static final String RECORD_START_PERMISSION = "replay.command.record.start";
    public static final String RECORD_STOP_PERMISSION = "replay.command.record.stop";
    public static final String CONTROL_PERMISSION = "replay.command.control";
    public static final String DEBUG_PERMISSION = "replay.command.debug";
    public static final String REPORT_PERMISSION = "replay.diagnostics.report";
    public static final String INSPECT_PERMISSION = "replay.diagnostics.inspect";
    public static final String DELETE_PERMISSION = "replay.command.delete";
    public static final String METADATA_READ_PERMISSION = "replay.command.metadata.read";
    public static final String METADATA_WRITE_PERMISSION = "replay.command.metadata.write";

    /** Runtime values used by command handlers without exposing implementation services. */
    public record Context(
            ReplayFramework framework,
            Optional<ViewerLifecycle> viewerEnvironment,
            Map<String, ReplayMetadataKey<?>> metadataKeys) {
        public Context {
            Objects.requireNonNull(framework, "framework");
            viewerEnvironment = Objects.requireNonNull(viewerEnvironment, "viewerEnvironment");
            metadataKeys = Map.copyOf(Objects.requireNonNull(metadataKeys, "metadataKeys"));
        }
    }

    private final JavaPlugin plugin;
    private final Supplier<Context> contextSupplier;
    private final ReplayRecordingCommands recordingCommands;
    private final ReplayDeleteCommand deleteCommand;
    private final ReplayDebugCommand debugCommand;
    private final ReplayReportCommands reportCommands;
    private final ReplayInspectCommands inspectCommands;
    private final ReplayEditCommands editCommands;

    private final ReplayListCommand listCommand;
    private final Consumer<Player> showcase;
    private final ReplayInfoCommand infoCommand;
    private final ReplayPlaybackCommands playbackCommands;
    private final ReplayMetadataCommands metadataCommands;

    /**
     * Creates a command composer. The context supplier may return {@code null}
     * while the runtime service is still bootstrapping.
     */
    public ReplayCommand(JavaPlugin plugin, Supplier<Context> contextSupplier) {
        this(plugin, contextSupplier, () -> Optional.empty());
    }

    /** Creates a command composer with a late-bound Studio replay browser. */
    public ReplayCommand(
            JavaPlugin plugin,
            Supplier<Context> contextSupplier,
            Supplier<Optional<ReplayBrowser>> browserSupplier) {
        this(plugin, contextSupplier, browserSupplier, player -> { });
    }

    /** Creates a command composer that can also open the dialog test. */
    public ReplayCommand(
            JavaPlugin plugin,
            Supplier<Context> contextSupplier,
            Supplier<Optional<ReplayBrowser>> browserSupplier,
            Consumer<Player> showcase) {
        this.showcase = Objects.requireNonNull(showcase, "showcase");
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.contextSupplier = Objects.requireNonNull(contextSupplier, "contextSupplier");
        Objects.requireNonNull(browserSupplier, "browserSupplier");
        this.recordingCommands = new ReplayRecordingCommands(plugin, contextSupplier);
        ReplayIdArgument replays = new ReplayIdArgument(contextSupplier);
        this.listCommand = new ReplayListCommand(plugin, contextSupplier, browserSupplier);
        this.infoCommand = new ReplayInfoCommand(plugin, contextSupplier, replays);
        this.playbackCommands = new ReplayPlaybackCommands(
                plugin, contextSupplier, replays, browserSupplier);
        this.metadataCommands = new ReplayMetadataCommands(
                plugin, contextSupplier, replays, new MetadataKeyArgument(contextSupplier));
        this.deleteCommand = new ReplayDeleteCommand(plugin, contextSupplier, replays);
        DiagnosticsAuditLog audit = new DiagnosticsAuditLog(plugin);
        this.reportCommands = new ReplayReportCommands(plugin, contextSupplier, replays, audit);
        this.inspectCommands = new ReplayInspectCommands(plugin, contextSupplier, replays, audit);
        this.editCommands = new ReplayEditCommands(plugin, contextSupplier, replays, audit);
        this.debugCommand = new ReplayDebugCommand(plugin, contextSupplier, reportCommands);
    }

    /** Builds a fresh literal node for Paper's reloadable command registrar. */
    public LiteralCommandNode<CommandSourceStack> buildTree() {
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal(ROOT);
        root.then(listCommand.build());
        // Tries the dialog kit; goes away once the replay list is built with it.
        root.then(Commands.literal("ui")
                .requires(permission(LIST_PERMISSION))
                .executes(command -> {
                    if (command.getSource().getSender() instanceof Player player) {
                        showcase.accept(player);
                    }
                    return 1;
                }));
        root.then(infoCommand.build());
        root.then(recordingCommands.build());
        playbackCommands.buildNodes().forEach(root::then);
        root.then(metadataCommands.build());
        root.then(deleteCommand.build());
        root.then(debugCommand.build());
        root.then(reportCommands.build());
        root.then(inspectCommands.build());
        root.then(editCommands.build());
        return root.build();
    }

    /** The events the commands react to, for the plugin to register. */
    public List<Listener> listeners() {
        return List.of(inspectCommands, editCommands);
    }

    @Override
    public void close() {
        inspectCommands.close();
        editCommands.close();
        recordingCommands.close();
        deleteCommand.close();
    }

    /** Returns a permission predicate for Brigadier's server-side visibility gate. */
    public static Predicate<CommandSourceStack> permission(String node) {
        Objects.requireNonNull(node, "node");
        return source -> source != null
                && source.getSender() != null
                && source.getSender().hasPermission(node);
    }

    /** Resolves the current runtime context or reports that bootstrap is pending. */
    public static Context requireContext(
            Supplier<Context> contextSupplier) throws CommandSyntaxException {
        Context context = contextSupplier.get();
        if (context == null) {
            throw syntax("replay-studio.common.framework-starting.error");
        }
        return context;
    }

    /** Resolves a player sender without accepting console or command blocks. */
    public static Player requirePlayer(CommandSourceStack source) throws CommandSyntaxException {
        CommandSender sender = source.getSender();
        if (sender instanceof Player player) {
            if (!player.isOnline()) {
                throw syntax("replay-studio.common.player-offline.error");
            }
            return player;
        }
        throw syntax("replay-studio.common.players-only.error");
    }

    /** Creates a Brigadier syntax failure with a translated message. */
    public static CommandSyntaxException syntax(String key, ComponentLike... arguments) {
        return new SimpleCommandExceptionType(MessageComponentSerializer.message()
                .serialize(Component.translatable(key, arguments))).create();
    }

    /** Completes an asynchronous service operation and returns its result to the Paper thread. */
    public static <T> void complete(
            JavaPlugin plugin,
            CommandSender sender,
            String operation,
            CompletionStage<T> stage,
            Consumer<T> success) {
        Objects.requireNonNull(plugin, "plugin");
        Objects.requireNonNull(sender, "sender");
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(success, "success");
        if (stage == null) {
            reportFailure(plugin, sender, operation, new NullPointerException("completion stage"));
            return;
        }
        stage.whenComplete((value, failure) -> onMain(plugin, () -> {
            if (failure != null) {
                reportFailure(plugin, sender, operation, unwrap(failure));
            } else {
                try {
                    success.accept(value);
                } catch (Throwable callbackFailure) {
                    reportFailure(plugin, sender, operation, callbackFailure);
                }
            }
        }));
    }

    /** Schedules a callback on the server thread without blocking the caller. */
    public static void onMain(JavaPlugin plugin, Runnable action) {
        Objects.requireNonNull(plugin, "plugin");
        Objects.requireNonNull(action, "action");
        if (Bukkit.isPrimaryThread()) {
            action.run();
            return;
        }
        if (!plugin.isEnabled()) {
            return;
        }
        try {
            plugin.getServer().getScheduler().runTask(plugin, action);
        } catch (RuntimeException rejected) {
            plugin.getLogger().log(Level.FINE, "Paper task rejected during plugin shutdown");
        }
    }

    /**
     * Logs an unexpected failure as an error and tells the sender, without its details.
     *
     * @param failed translation key of the message that tells what failed
     */
    public static void reportFailure(
            JavaPlugin plugin,
            CommandSender sender,
            String failed,
            Throwable failure) {
        Component message = Component.translatable(failed);
        if (unwrap(failure) instanceof StudioResourcePackService.HandshakeException pack) {
            // The client's choice or download, not a fault of the server.
            plugin.getLogger().info(pack.getMessage());
            message = pack.message();
        } else {
            plugin.getLogger().log(Level.SEVERE, "Command failed: " + failed, unwrap(failure));
        }
        if (sender instanceof Player player && !player.isOnline()) {
            return;
        }
        sender.sendMessage(message);
    }

    /** Unwraps CompletionStage wrappers without exposing internal exception text. */
    public static Throwable unwrap(Throwable failure) {
        Throwable current = failure == null ? new IllegalStateException("unknown failure") : failure;
        while ((current instanceof CompletionException
                || current instanceof java.util.concurrent.ExecutionException)
                && current.getCause() != null) {
            current = current.getCause();
        }
        return current;
    }

}
