package dev.voldechse.replayframework.example.command.subcommand;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.voldechse.replayframework.api.diagnostics.PublishedReport;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.playback.PlaybackSession;
import dev.voldechse.replayframework.example.command.ChatText;
import dev.voldechse.replayframework.example.command.ReplayCommand;
import dev.voldechse.replayframework.example.command.argument.ReplaySuggestions;
import dev.voldechse.replayframework.example.diagnostics.DiagnosticsAuditLog;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Supplier;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * {@code /replay report <replay>} and {@code /replay debug report}: publishes
 * a diagnostics report, tells only the sender how to open it, and records in
 * {@code plugins/ReplayExample/diagnostics/audit.log} who published what.
 * The key of a report is never logged.
 */
public final class ReplayReportCommands {

    private final JavaPlugin plugin;
    private final Supplier<ReplayCommand.Context> contextSupplier;
    private final ReplaySuggestions suggestions;
    private final DiagnosticsAuditLog audit;

    public ReplayReportCommands(
            JavaPlugin plugin,
            Supplier<ReplayCommand.Context> contextSupplier,
            ReplaySuggestions suggestions,
            DiagnosticsAuditLog audit) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.contextSupplier = Objects.requireNonNull(contextSupplier, "contextSupplier");
        this.suggestions = Objects.requireNonNull(suggestions, "suggestions");
        this.audit = Objects.requireNonNull(audit, "audit");
    }

    /** {@code /replay report <replay>}. */
    public LiteralArgumentBuilder<CommandSourceStack> build() {
        return Commands.literal("report")
                .requires(ReplayCommand.permission(ReplayCommand.REPORT_PERMISSION))
                .then(Commands.argument("replay", StringArgumentType.word())
                        .suggests(suggestions.replayIds())
                        .executes(this::publishReplay));
    }

    /** {@code report} below {@code /replay debug}: the sender's own playback session. */
    public LiteralArgumentBuilder<CommandSourceStack> buildSession() {
        return Commands.literal("report")
                .requires(ReplayCommand.permission(ReplayCommand.REPORT_PERMISSION))
                .executes(this::publishSession);
    }

    private int publishReplay(CommandContext<CommandSourceStack> command) throws CommandSyntaxException {
        ReplayCommand.requirePermission(command.getSource(), ReplayCommand.REPORT_PERMISSION);
        ReplayCommand.Context runtime = ReplayCommand.requireContext(contextSupplier);
        ReplayId replayId = ReplayCommand.replayId(StringArgumentType.getString(command, "replay"));
        CommandSender sender = command.getSource().getSender();
        ReplayCommand.message(sender, "Building the report of replay " + replayId.value() + " ...");
        ReplayCommand.complete(plugin, sender, "Replay report",
                runtime.framework().diagnostics().publishReplayReport(replayId),
                published -> announce(sender, published));
        return 1;
    }

    private int publishSession(CommandContext<CommandSourceStack> command) throws CommandSyntaxException {
        ReplayCommand.requirePermission(command.getSource(), ReplayCommand.REPORT_PERMISSION);
        ReplayCommand.Context runtime = ReplayCommand.requireContext(contextSupplier);
        Player player = ReplayCommand.requirePlayer(command.getSource());
        PlaybackSession session = runtime.viewerEnvironment()
                .flatMap(environment -> environment.playback(player.getUniqueId()))
                .orElseThrow(() -> ReplayCommand.syntax("The player has no active playback session"));
        ReplayCommand.complete(plugin, player, "Session report",
                runtime.framework().diagnostics().publishSessionReport(session),
                published -> announce(player, published));
        return 1;
    }

    private void announce(CommandSender sender, PublishedReport published) {
        audit.record(sender, auditEntry(published));
        List<Component> lines = sender instanceof Player ? chat(published) : console(published);
        lines.forEach(sender::sendMessage);
    }

    static List<Component> chat(PublishedReport published) {
        String about = (published.kind() == PublishedReport.Kind.REPLAY ? "Replay" : "Session")
                + " report of " + published.replayId().value()
                + "\nContains player and world names.";
        List<Component> lines = new ArrayList<>();
        published.uploadFailure().ifPresent(reason -> lines.add(ChatText.prefix()
                .append(ChatText.warning("Upload failed (" + reason + "); saved as a file instead."))));
        if (published.file().isEmpty()) {
            published.link().ifPresent(link -> lines.add(ChatText.prefix()
                    .append(Component.text("Report ready. "))
                    .append(ChatText.button("Open diagnostics report", ClickEvent.openUrl(link.toString()),
                            about + "\nAnyone with the link can read it."))));
            return lines;
        }
        lines.add(ChatText.prefix().append(Component.text("Report written to " + published.location())));
        Component actions = ChatText.prefix()
                .append(ChatText.button("Copy key", ClickEvent.copyToClipboard(published.key()),
                        about + "\nWhoever has the file and this key can read it."));
        if (published.link().isPresent()) {
            actions = actions.append(Component.space()).append(ChatText.button("Open viewer",
                    ClickEvent.openUrl(published.link().get().toString()),
                    "Drop the report file on the viewer and paste the key."));
        }
        lines.add(actions);
        return lines;
    }

    /** The console cannot click, so it gets the link or the key as text. */
    static List<Component> console(PublishedReport published) {
        List<Component> lines = new ArrayList<>();
        published.uploadFailure().ifPresent(reason ->
                lines.add(Component.text("Upload failed (" + reason + "); saved as a file instead.")));
        if (published.file().isEmpty()) {
            published.link().ifPresent(link -> lines.add(Component.text("Report ready: " + link)));
        } else {
            lines.add(Component.text("Report written to " + published.location()));
            lines.add(Component.text("Key: " + published.key()));
            published.link().ifPresent(link -> lines.add(Component.text("Viewer: " + link)));
        }
        return lines;
    }

    /** What the audit log keeps of a published report: never its key. */
    static String auditEntry(PublishedReport published) {
        return "kind=%s replay=%s location=%s".formatted(
                published.kind().name().toLowerCase(Locale.ROOT), published.replayId().value(),
                published.location());
    }
}
