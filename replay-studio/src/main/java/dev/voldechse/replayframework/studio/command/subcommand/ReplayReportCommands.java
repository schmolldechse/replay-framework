package dev.voldechse.replayframework.studio.command.subcommand;

import dev.voldechse.replayframework.studio.message.StudioArguments;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.minimessage.translation.Argument;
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
        ReplayCommand.Context runtime = ReplayCommand.requireContext(contextSupplier);
        ReplayId replayId = ReplayCommand.replayId(StringArgumentType.getString(command, "replay"));
        CommandSender sender = command.getSource().getSender();
        sender.sendMessage(Component.translatable("replay-studio.report.creation-started.message",
                StudioArguments.id("id", sender, replayId.value())));
        ReplayCommand.complete(plugin, sender, "replay-studio.report.creation-failed.error",
                runtime.framework().diagnostics().publishReplayReport(replayId),
                published -> announce(sender, published));
        return 1;
    }

    private int publishSession(CommandContext<CommandSourceStack> command) throws CommandSyntaxException {
        ReplayCommand.Context runtime = ReplayCommand.requireContext(contextSupplier);
        Player player = ReplayCommand.requirePlayer(command.getSource());
        PlaybackSession session = runtime.viewerEnvironment()
                .flatMap(environment -> environment.playback(player.getUniqueId()))
                .orElseThrow(() -> ReplayCommand.syntax("replay-studio.playback.none-active.error"));
        ReplayCommand.complete(plugin, player, "replay-studio.report.creation-failed.error",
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
        Component about = Component.translatable(published.kind() == PublishedReport.Kind.REPLAY
                        ? "replay-studio.report.replay-contents.hover" : "replay-studio.report.playback-contents.hover", Argument.string("id", String.valueOf(published.replayId().value())));
        List<Component> lines = new ArrayList<>();
        published.uploadFailure().ifPresent(reason -> lines.add(Component.translatable("replay-studio.report.upload-failed.warning",
                Argument.string("reason", String.valueOf(reason)))));
        if (published.file().isEmpty()) {
            published.link().ifPresent(link -> lines.add(Component.translatable("replay-studio.report.ready.message")
                            .append(Component.space())
                            .append(Component.translatable("replay-studio.report.open.button")
                                    .clickEvent(ClickEvent.openUrl(link.toString()))
                                    .hoverEvent(HoverEvent.showText(about.appendNewline()
                                            .append(Component.translatable("replay-studio.report.link-access.hover")))))));
            return lines;
        }
        lines.add(Component.translatable("replay-studio.report.file-saved.message",
                Argument.string("location", published.location())));
        Component actions = Component.translatable("replay-studio.common.prefix.message").append(Component.translatable("replay-studio.report.copy-key.button")
                .clickEvent(ClickEvent.copyToClipboard(published.key()))
                .hoverEvent(HoverEvent.showText(about.appendNewline().append(Component.translatable("replay-studio.report.key-access.hover")))));
        if (published.link().isPresent()) {
            actions = actions.append(Component.space()).append(Component.translatable("replay-studio.report.open-viewer.button")
                    .clickEvent(ClickEvent.openUrl(published.link().get().toString()))
                    .hoverEvent(HoverEvent.showText(Component.translatable("replay-studio.report.open-viewer.hover"))));
        }
        lines.add(actions);
        return lines;
    }

    /** The console cannot click, so it gets the link or the key as text. */
    static List<Component> console(PublishedReport published) {
        List<Component> lines = new ArrayList<>();
        published.uploadFailure().ifPresent(reason -> lines.add(
                Component.translatable("replay-studio.report.upload-failed.warning",
                        Argument.string("reason", String.valueOf(reason)))));
        if (published.file().isEmpty()) {
            published.link().ifPresent(link -> lines.add(
                    Component.translatable("replay-studio.report.link.console",
                            Argument.string("link", String.valueOf(link)))));
        } else {
            lines.add(Component.translatable("replay-studio.report.file-saved.message",
                    Argument.string("location", published.location())));
            lines.add(Component.translatable("replay-studio.report.key.console",
                    Argument.string("key", published.key())));
            published.link().ifPresent(link -> lines.add(
                    Component.translatable("replay-studio.report.viewer-link.console",
                            Argument.string("link", String.valueOf(link)))));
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
