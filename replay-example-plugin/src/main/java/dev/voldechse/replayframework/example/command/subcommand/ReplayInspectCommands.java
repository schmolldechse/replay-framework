package dev.voldechse.replayframework.example.command.subcommand;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.voldechse.replayframework.api.diagnostics.inspect.remote.RemoteInspectionEnd;
import dev.voldechse.replayframework.api.diagnostics.inspect.remote.RemoteInspectionService;
import dev.voldechse.replayframework.api.diagnostics.inspect.remote.RemoteInspectionSession;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.example.command.ChatText;
import dev.voldechse.replayframework.example.command.ReplayCommand;
import dev.voldechse.replayframework.example.command.argument.ReplaySuggestions;
import dev.voldechse.replayframework.example.diagnostics.DiagnosticsAuditLog;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.net.URI;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * {@code /replay inspect <replay>} and {@code /replay inspect stop}: lets a
 * browser look at the packets of a stored replay. Only the sender gets the
 * link, hears of every browser that connects and, by leaving the server,
 * ends the inspection. The audit log names who inspected what, never the
 * link.
 *
 * <p>Every field is used on the server thread.</p>
 */
public final class ReplayInspectCommands implements Listener, AutoCloseable {

    private final JavaPlugin plugin;
    private final Supplier<ReplayCommand.Context> contextSupplier;
    private final ReplaySuggestions suggestions;
    private final DiagnosticsAuditLog audit;
    private final Map<Object, RemoteInspectionSession> sessions = new HashMap<>();
    private final Set<Object> opening = new HashSet<>();
    private boolean closed;

    public ReplayInspectCommands(
            JavaPlugin plugin,
            Supplier<ReplayCommand.Context> contextSupplier,
            ReplaySuggestions suggestions,
            DiagnosticsAuditLog audit) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.contextSupplier = Objects.requireNonNull(contextSupplier, "contextSupplier");
        this.suggestions = Objects.requireNonNull(suggestions, "suggestions");
        this.audit = Objects.requireNonNull(audit, "audit");
    }

    /** {@code /replay inspect}. */
    public LiteralArgumentBuilder<CommandSourceStack> build() {
        return Commands.literal("inspect")
                .requires(ReplayCommand.permission(ReplayCommand.INSPECT_PERMISSION))
                .then(Commands.literal("stop").executes(this::stop))
                .then(Commands.argument("replay", StringArgumentType.word())
                        .suggests(suggestions.replayIds())
                        .executes(this::start));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        RemoteInspectionSession session = sessions.get(owner(event.getPlayer()));
        if (session != null) {
            session.close();
        }
    }

    /** Ends every inspection started by these commands. */
    @Override
    public void close() {
        closed = true;
        List.copyOf(sessions.values()).forEach(RemoteInspectionSession::close);
    }

    private int start(CommandContext<CommandSourceStack> command) throws CommandSyntaxException {
        ReplayCommand.requirePermission(command.getSource(), ReplayCommand.INSPECT_PERMISSION);
        ReplayCommand.Context runtime = ReplayCommand.requireContext(contextSupplier);
        RemoteInspectionService remote = runtime.framework().diagnostics().remoteInspection();
        if (!remote.available()) {
            throw ReplayCommand.syntax(
                    "Inspection is not configured; see diagnostics.inspector of the framework configuration");
        }
        ReplayId replayId = ReplayCommand.replayId(StringArgumentType.getString(command, "replay"));
        CommandSender sender = command.getSource().getSender();
        Object owner = owner(sender);
        if (!opening.add(owner)) {
            throw ReplayCommand.syntax("An inspection is already being opened");
        }
        // One inspection per sender: a new one replaces the old.
        RemoteInspectionSession previous = sessions.get(owner);
        if (previous != null) {
            previous.close();
        }
        ReplayCommand.message(sender, "Opening replay " + replayId.value() + " for inspection ...");
        remote.start(replayId, browsers -> ReplayCommand.onMain(plugin,
                        () -> tell(sender, connected(replayId, browsers, sender instanceof Player))))
                .whenComplete((session, failure) -> ReplayCommand.onMain(plugin, () -> {
                    opening.remove(owner);
                    if (failure != null) {
                        ReplayCommand.reportFailure(plugin, sender, "Replay inspection", failure);
                    } else {
                        opened(sender, owner, session);
                    }
                }));
        return 1;
    }

    private int stop(CommandContext<CommandSourceStack> command) throws CommandSyntaxException {
        ReplayCommand.requirePermission(command.getSource(), ReplayCommand.INSPECT_PERMISSION);
        CommandSender sender = command.getSource().getSender();
        RemoteInspectionSession session = sessions.get(owner(sender));
        if (session == null) {
            throw ReplayCommand.syntax("You have no open inspection");
        }
        session.close();
        return 1;
    }

    private void opened(CommandSender sender, Object owner, RemoteInspectionSession session) {
        ReplayId replayId = session.replayId();
        audit.record(sender, startedEntry(replayId));
        sessions.put(owner, session);
        session.ended().thenAccept(end -> {
            // Written on this thread: at shutdown no task reaches the server thread anymore.
            audit.record(sender, endedEntry(replayId, end));
            ReplayCommand.onMain(plugin, () -> {
                sessions.remove(owner, session);
                tell(sender, List.of(ended(replayId, end, sender instanceof Player)));
            });
        });
        if (closed || sender instanceof Player player && !player.isOnline()) {
            session.close();
            return;
        }
        tell(sender, sender instanceof Player
                ? chat(replayId, session.link())
                : console(replayId, session.link()));
    }

    private static void tell(CommandSender sender, List<Component> lines) {
        if (sender instanceof Player player && !player.isOnline()) {
            return;
        }
        lines.forEach(sender::sendMessage);
    }

    static List<Component> chat(ReplayId replayId, URI link) {
        String about = "Packets of replay " + replayId.value()
                + "\nThey hold chat, inventories, UUIDs and skins."
                + "\nAnyone with the link can read them while the inspection is open.";
        return List.of(ChatText.prefix()
                .append(Component.text("Inspection open. "))
                .append(ChatText.button("Open packet inspector", ClickEvent.openUrl(link.toString()), about))
                .append(Component.space())
                .append(ChatText.button("Stop", ClickEvent.runCommand("/replay inspect stop"),
                        "Ends the inspection. Leaving the server ends it too.")));
    }

    /** The console cannot click, so it gets the link as text, which its log then holds. */
    static List<Component> console(ReplayId replayId, URI link) {
        return List.of(
                Component.text("Inspection of replay " + replayId.value() + " open: " + link),
                Component.text("The link is now in the server log. Anyone with it can read the packets"
                        + " until the inspection ends (/replay inspect stop)."));
    }

    static List<Component> connected(ReplayId replayId, int browsers, boolean player) {
        String text = "A browser connected to your inspection of " + replayId.value()
                + " (" + browsers + " connected). Not you? /replay inspect stop";
        return List.of(player ? ChatText.prefix().append(ChatText.warning(text)) : Component.text(text));
    }

    private static Component ended(ReplayId replayId, RemoteInspectionEnd end, boolean player) {
        String why = switch (end.reason()) {
            case STOPPED -> "stopped";
            case NO_BROWSER -> "no browser connected";
            case BROWSERS_GONE -> "the browser left";
            case IDLE -> "unused for too long";
            case RELAY_LOST -> "the relay connection broke";
            case SHUTDOWN -> "the server is shutting down";
        };
        Component text = Component.text("Inspection of " + replayId.value() + " ended: " + why + ".");
        return player ? ChatText.prefix().append(text) : text;
    }

    static String startedEntry(ReplayId replayId) {
        return "inspection=started replay=" + replayId.value();
    }

    static String endedEntry(ReplayId replayId, RemoteInspectionEnd end) {
        return "inspection=ended replay=%s reason=%s connections=%d packets=%d".formatted(
                replayId.value(), end.reason().name().toLowerCase(Locale.ROOT),
                end.connections(), end.packetsOpened());
    }

    private static Object owner(CommandSender sender) {
        return sender instanceof Player player ? player.getUniqueId() : sender.getName();
    }
}
