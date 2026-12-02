package dev.voldechse.replayframework.example.command.subcommand;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.voldechse.replayframework.api.diagnostics.PublishedReport;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.playback.PlaybackSession;
import dev.voldechse.replayframework.example.command.ReplayCommand;
import dev.voldechse.replayframework.example.command.argument.ReplaySuggestions;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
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

    private static final TextColor ACCENT = TextColor.color(0xA5A0F5);
    private static final TextColor WARNING = TextColor.color(0xFAB219);

    private final JavaPlugin plugin;
    private final Supplier<ReplayCommand.Context> contextSupplier;
    private final ReplaySuggestions suggestions;

    public ReplayReportCommands(
            JavaPlugin plugin,
            Supplier<ReplayCommand.Context> contextSupplier,
            ReplaySuggestions suggestions) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.contextSupplier = Objects.requireNonNull(contextSupplier, "contextSupplier");
        this.suggestions = Objects.requireNonNull(suggestions, "suggestions");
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
        ReplayId replayId = replayId(StringArgumentType.getString(command, "replay"));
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
        audit(sender, published);
        List<Component> lines = sender instanceof Player ? chat(published) : console(published);
        lines.forEach(sender::sendMessage);
    }

    static List<Component> chat(PublishedReport published) {
        String about = (published.kind() == PublishedReport.Kind.REPLAY ? "Replay" : "Session")
                + " report of " + published.replayId().value()
                + "\nContains player and world names.";
        List<Component> lines = new ArrayList<>();
        published.uploadFailure().ifPresent(reason -> lines.add(prefix()
                .append(Component.text("Upload failed (" + reason + "); saved as a file instead.", WARNING))));
        if (published.file().isEmpty()) {
            published.link().ifPresent(link -> lines.add(prefix()
                    .append(Component.text("Report ready. "))
                    .append(button("Open diagnostics report", ClickEvent.openUrl(link.toString()),
                            about + "\nAnyone with the link can read it."))));
            return lines;
        }
        lines.add(prefix().append(Component.text("Report written to " + published.location())));
        Component actions = prefix()
                .append(button("Copy key", ClickEvent.copyToClipboard(published.key()),
                        about + "\nWhoever has the file and this key can read it."));
        if (published.link().isPresent()) {
            actions = actions.append(Component.space()).append(button("Open viewer",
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

    /** One line per published report, without its key. */
    static String auditLine(Instant time, String sender, UUID senderId, PublishedReport published) {
        return "%s sender=%s%s kind=%s replay=%s location=%s".formatted(
                time, sender, senderId == null ? "" : " uuid=" + senderId,
                published.kind().name().toLowerCase(Locale.ROOT), published.replayId().value(),
                published.location());
    }

    private void audit(CommandSender sender, PublishedReport published) {
        UUID senderId = sender instanceof Player player ? player.getUniqueId() : null;
        Path log = plugin.getDataFolder().toPath().resolve("diagnostics").resolve("audit.log");
        try {
            Files.createDirectories(log.getParent());
            Files.writeString(log,
                    auditLine(Instant.now(), sender.getName(), senderId, published) + System.lineSeparator(),
                    StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException failure) {
            plugin.getLogger().log(Level.WARNING, "The report audit log cannot be written", failure);
        }
    }

    private static Component prefix() {
        return Component.text("Replay » ", ACCENT, TextDecoration.BOLD)
                .append(Component.empty().color(NamedTextColor.WHITE));
    }

    private static Component button(String label, ClickEvent click, String hover) {
        return Component.text("[" + label + "]", ACCENT)
                .decorate(TextDecoration.UNDERLINED)
                .clickEvent(click)
                .hoverEvent(HoverEvent.showText(Component.text(hover)));
    }

    private static ReplayId replayId(String value) throws CommandSyntaxException {
        try {
            return new ReplayId(UUID.fromString(value));
        } catch (IllegalArgumentException failure) {
            throw ReplayCommand.syntax("Replay ID is not a UUID");
        }
    }
}
