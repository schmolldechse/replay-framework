package dev.voldechse.replayframework.studio.command.subcommand;

import dev.voldechse.replayframework.studio.message.StudioArguments;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.minimessage.translation.Argument;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.voldechse.replayframework.api.diagnostics.inspect.remote.RemoteInspectionService;
import dev.voldechse.replayframework.api.diagnostics.inspect.remote.RemoteInspectionSession;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.remote.RemoteSessionEnd;
import dev.voldechse.replayframework.studio.command.ReplayCommand;
import dev.voldechse.replayframework.studio.command.SenderSessions;
import dev.voldechse.replayframework.studio.command.argument.ReplaySuggestions;
import dev.voldechse.replayframework.studio.diagnostics.DiagnosticsAuditLog;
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
        ReplayCommand.Context runtime = ReplayCommand.requireContext(contextSupplier);
        RemoteInspectionService remote = runtime.framework().diagnostics().remoteInspection();
        if (!remote.available()) {
            throw ReplayCommand.syntax("replay-studio.inspection.not-configured.error");
        }
        ReplayId replayId = ReplayCommand.replayId(StringArgumentType.getString(command, "replay"));
        CommandSender sender = command.getSource().getSender();
        boolean opening = sessions.open(sender, "replay-studio.inspection.open-failed.error", () -> {
            sender.sendMessage(Component.translatable("replay-studio.inspection.opening.message",
                    StudioArguments.id("id", sender, replayId.value())));
            return remote.start(replayId, browsers -> ReplayCommand.onMain(plugin,
                    () -> SenderSessions.tell(sender, connected(replayId, browsers))));
        });
        if (!opening) {
            throw ReplayCommand.syntax("replay-studio.inspection.already-opening.error");
        }
        return 1;
    }

    private int stop(CommandContext<CommandSourceStack> command) throws CommandSyntaxException {
        sessions.of(command.getSource().getSender())
                .orElseThrow(() -> ReplayCommand.syntax("replay-studio.inspection.none-open.error"))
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
            return ReplayInspectCommands.ended(session.replayId(), end);
        }
    }

    static List<Component> chat(ReplayId replayId, URI link) {
        return List.of(Component.translatable("replay-studio.inspection.ready.message")
                .append(Component.space())
                .append(Component.translatable("replay-studio.inspection.open-link.button")
                        .clickEvent(ClickEvent.openUrl(link.toString()))
                        .hoverEvent(HoverEvent.showText(Component.translatable("replay-studio.inspection.open-link.hover",
                                Argument.string("id", String.valueOf(replayId.value()))))))
                .append(Component.space())
                .append(Component.translatable("replay-studio.common.session-stop.button")
                        .clickEvent(ClickEvent.runCommand("/replay inspect stop"))
                        .hoverEvent(HoverEvent.showText(Component.translatable("replay-studio.inspection.stop.hover")))));
    }

    /** The console cannot click, so it gets the link as text, which its log then holds. */
    static List<Component> console(ReplayId replayId, URI link) {
        return List.of(
                Component.translatable("replay-studio.inspection.link.console",
                        Argument.string("id", String.valueOf(replayId.value())),
                        Argument.string("link", String.valueOf(link))),
                Component.translatable("replay-studio.inspection.link-logged.console"));
    }

    static List<Component> connected(ReplayId replayId, int browsers) {
        return List.of(Component.translatable("replay-studio.inspection.browser-connected.warning",
                Argument.string("id", String.valueOf(replayId.value())),
                Argument.string("count", String.valueOf(browsers))));
    }

    private static Component ended(ReplayId replayId, RemoteSessionEnd end) {
        return Component.translatable("replay-studio.inspection.ended.message",
                Argument.string("id", String.valueOf(replayId.value())),
                Argument.component("reason", Component.translatable(SessionEndKeys.of(end))));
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
