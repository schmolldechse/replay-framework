package dev.voldechse.replayframework.example.command.subcommand;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.voldechse.replayframework.api.diagnostics.inspect.remote.RemoteInspectionService;
import dev.voldechse.replayframework.api.diagnostics.inspect.remote.RemoteInspectionSession;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.remote.RemoteSessionEnd;
import dev.voldechse.replayframework.example.command.ChatText;
import dev.voldechse.replayframework.example.command.ReplayCommand;
import dev.voldechse.replayframework.example.command.SenderSessions;
import dev.voldechse.replayframework.example.command.argument.ReplaySuggestions;
import dev.voldechse.replayframework.example.diagnostics.DiagnosticsAuditLog;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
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
 * <p>Every method is called on the server thread.</p>
 */
public final class ReplayInspectCommands implements Listener, AutoCloseable {

    private final JavaPlugin plugin;
    private final Supplier<ReplayCommand.Context> contextSupplier;
    private final ReplaySuggestions suggestions;
    private final SenderSessions<RemoteInspectionSession> sessions;

    public ReplayInspectCommands(
            JavaPlugin plugin,
            Supplier<ReplayCommand.Context> contextSupplier,
            ReplaySuggestions suggestions,
            DiagnosticsAuditLog audit) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.contextSupplier = Objects.requireNonNull(contextSupplier, "contextSupplier");
        this.suggestions = Objects.requireNonNull(suggestions, "suggestions");
        this.sessions = new SenderSessions<>(plugin, audit, new InspectionVoice());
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
        sessions.of(event.getPlayer()).ifPresent(RemoteInspectionSession::close);
    }

    /** Ends every inspection started by these commands. */
    @Override
    public void close() {
        sessions.close();
    }

    private int start(CommandContext<CommandSourceStack> command) throws CommandSyntaxException {
        ReplayCommand.requirePermission(command.getSource(), ReplayCommand.INSPECT_PERMISSION);
        ReplayCommand.Context runtime = ReplayCommand.requireContext(contextSupplier);
        RemoteInspectionService remote = runtime.framework().diagnostics().remoteInspection();
        if (!remote.available()) {
            throw ReplayCommand.syntax(
                    "Inspection is not configured; see diagnostics.inspector and relay of the framework configuration");
        }
        ReplayId replayId = ReplayCommand.replayId(StringArgumentType.getString(command, "replay"));
        CommandSender sender = command.getSource().getSender();
        boolean opening = sessions.open(sender, "Replay inspection", () -> {
            ReplayCommand.message(sender, "Opening replay " + replayId.value() + " for inspection ...");
            return remote.start(replayId, browsers -> ReplayCommand.onMain(plugin,
                    () -> SenderSessions.tell(sender, connected(replayId, browsers, sender instanceof Player))));
        });
        if (!opening) {
            throw ReplayCommand.syntax("An inspection is already being opened");
        }
        return 1;
    }

    private int stop(CommandContext<CommandSourceStack> command) throws CommandSyntaxException {
        ReplayCommand.requirePermission(command.getSource(), ReplayCommand.INSPECT_PERMISSION);
        sessions.of(command.getSource().getSender())
                .orElseThrow(() -> ReplayCommand.syntax("You have no open inspection"))
                .close();
        return 1;
    }

    private static final class InspectionVoice implements SenderSessions.Voice<RemoteInspectionSession> {

        @Override
        public String startedEntry(RemoteInspectionSession session) {
            return ReplayInspectCommands.startedEntry(session.replayId());
        }

        @Override
        public String endedEntry(RemoteInspectionSession session, RemoteSessionEnd end) {
            return ReplayInspectCommands.endedEntry(session.replayId(), end, session.packetsOpened());
        }

        @Override
        public List<Component> opened(RemoteInspectionSession session, boolean player) {
            return player ? chat(session.replayId(), session.link()) : console(session.replayId(), session.link());
        }

        @Override
        public Component ended(RemoteInspectionSession session, RemoteSessionEnd end, boolean player) {
            return ReplayInspectCommands.ended(session.replayId(), end, player);
        }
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

    private static Component ended(ReplayId replayId, RemoteSessionEnd end, boolean player) {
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

    static String endedEntry(ReplayId replayId, RemoteSessionEnd end, int packetsOpened) {
        return "inspection=ended replay=%s reason=%s connections=%d packets=%d".formatted(
                replayId.value(), end.reason().name().toLowerCase(Locale.ROOT),
                end.connections(), packetsOpened);
    }
}
