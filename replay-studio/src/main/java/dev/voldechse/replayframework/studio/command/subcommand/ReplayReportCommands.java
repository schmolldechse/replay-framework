package dev.voldechse.replayframework.studio.command.subcommand;

import dev.voldechse.replayframework.studio.message.Messages;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.voldechse.replayframework.api.diagnostics.PublishedReport;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.playback.PlaybackSession;
import dev.voldechse.replayframework.studio.command.ReplayCommand;
import dev.voldechse.replayframework.studio.command.argument.ReplaySuggestions;
import dev.voldechse.replayframework.studio.diagnostics.DiagnosticsAuditLog;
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
 * {@code plugins/ReplayStudio/diagnostics/audit.log} who published what.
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
        Messages.info(sender, "studio.report.building",
                Messages.arg("id", Messages.id(sender, replayId.value())));
        ReplayCommand.complete(plugin, sender, "studio.operation.report",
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
                .orElseThrow(() -> ReplayCommand.syntax("studio.error.no_playback"));
        ReplayCommand.complete(plugin, player, "studio.operation.report",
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
        Component about = Messages.text(published.kind() == PublishedReport.Kind.REPLAY
                        ? "studio.report.about.replay" : "studio.report.about.session",
                Messages.arg("id", published.replayId().value()));
        List<Component> lines = new ArrayList<>();
        published.uploadFailure().ifPresent(reason -> lines.add(Messages.line(true, Messages.Kind.WARNING,
                Messages.text("studio.report.upload_failed", Messages.arg("reason", reason)))));
        if (published.file().isEmpty()) {
            published.link().ifPresent(link -> lines.add(Messages.line(true, Messages.Kind.SUCCESS,
                    Messages.text("studio.report.ready")
                            .append(Component.space())
                            .append(Messages.button("studio.report.open", ClickEvent.openUrl(link.toString()),
                                    about.appendNewline()
                                            .append(Messages.text("studio.report.link_warning")))))));
            return lines;
        }
        lines.add(Messages.line(true, Messages.Kind.SUCCESS,
                Messages.text("studio.report.written", Messages.arg("location", published.location()))));
        Component actions = Component.empty().append(Messages.button("studio.report.copy_key",
                ClickEvent.copyToClipboard(published.key()),
                about.appendNewline().append(Messages.text("studio.report.key_warning"))));
        if (published.link().isPresent()) {
            actions = actions.append(Component.space()).append(Messages.button("studio.report.viewer",
                    ClickEvent.openUrl(published.link().get().toString()),
                    Messages.text("studio.report.viewer.hover")));
        }
        lines.add(Messages.line(true, Messages.Kind.INFO, actions));
        return lines;
    }

    /** The console cannot click, so it gets the link or the key as text. */
    static List<Component> console(PublishedReport published) {
        List<Component> lines = new ArrayList<>();
        published.uploadFailure().ifPresent(reason -> lines.add(
                Messages.text("studio.report.upload_failed", Messages.arg("reason", reason))));
        if (published.file().isEmpty()) {
            published.link().ifPresent(link -> lines.add(
                    Messages.text("studio.report.console.link", Messages.arg("link", link))));
        } else {
            lines.add(Messages.text("studio.report.written", Messages.arg("location", published.location())));
            lines.add(Messages.text("studio.report.console.key", Messages.arg("key", published.key())));
            published.link().ifPresent(link -> lines.add(
                    Messages.text("studio.report.console.viewer", Messages.arg("link", link))));
        }
        return lines.stream().map(Messages::english).toList();
    }

    /** What the audit log keeps of a published report: never its key. */
    static String auditEntry(PublishedReport published) {
        return "kind=%s replay=%s location=%s".formatted(
                published.kind().name().toLowerCase(Locale.ROOT), published.replayId().value(),
                published.location());
    }
}
