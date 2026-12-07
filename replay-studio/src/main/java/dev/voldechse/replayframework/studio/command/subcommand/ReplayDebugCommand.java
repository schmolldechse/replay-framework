package dev.voldechse.replayframework.studio.command.subcommand;

import net.kyori.adventure.text.Component;
import dev.voldechse.replayframework.studio.message.Messages;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.voldechse.replayframework.api.playback.PlaybackMetrics;
import dev.voldechse.replayframework.api.playback.PlaybackSession;
import dev.voldechse.replayframework.studio.command.ReplayCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Supplier;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * {@code /replay debug}: the measurements of the viewer's own playback
 * session; {@code /replay debug dump} writes them to
 * {@code plugins/ReplayStudio/diagnostics/<session>.json}, and
 * {@code /replay debug report} publishes them.
 */
public final class ReplayDebugCommand {

    private final JavaPlugin plugin;
    private final Supplier<ReplayCommand.Context> contextSupplier;
    private final ReplayReportCommands reports;

    public ReplayDebugCommand(
            JavaPlugin plugin,
            Supplier<ReplayCommand.Context> contextSupplier,
            ReplayReportCommands reports) {
        this.reports = Objects.requireNonNull(reports, "reports");
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.contextSupplier = Objects.requireNonNull(contextSupplier, "contextSupplier");
    }

    public LiteralArgumentBuilder<CommandSourceStack> build() {
        return Commands.literal("debug")
                .requires(ReplayCommand.permission(ReplayCommand.DEBUG_PERMISSION))
                .executes(this::executeShow)
                .then(Commands.literal("dump").executes(this::executeDump))
                .then(reports.buildSession());
    }

    private int executeShow(CommandContext<CommandSourceStack> command) throws CommandSyntaxException {
        PlaybackSession session = session(command);
        CommandSender sender = command.getSource().getSender();
        lines(session.metrics()).forEach(line ->
                sender.sendMessage(sender instanceof Player ? line : Messages.english(line)));
        return 1;
    }

    private int executeDump(CommandContext<CommandSourceStack> command) throws CommandSyntaxException {
        PlaybackSession session = session(command);
        CommandSender sender = command.getSource().getSender();
        Path target = plugin.getDataFolder().toPath()
                .resolve("diagnostics")
                .resolve(session.id().value() + ".json");
        try {
            Files.createDirectories(target.getParent());
            Files.write(target, ReplayCommand.requireContext(contextSupplier)
                    .framework().diagnostics().sessionReport(session));
            Messages.success(sender, "studio.debug.dumped", Messages.arg("path", target));
        } catch (IOException | RuntimeException failure) {
            ReplayCommand.reportFailure(plugin, sender, "studio.operation.dump", failure);
        }
        return 1;
    }

    private PlaybackSession session(CommandContext<CommandSourceStack> command) throws CommandSyntaxException {
        ReplayCommand.Context runtime = ReplayCommand.requireContext(contextSupplier);
        Player player = ReplayCommand.requirePlayer(command.getSource());
        return runtime.viewerEnvironment()
                .flatMap(environment -> environment.playback(player.getUniqueId()))
                .orElseThrow(() -> ReplayCommand.syntax("studio.error.no_playback"));
    }

    static java.util.List<Component> lines(PlaybackMetrics metrics) {
        PlaybackMetrics.Buffering buffering = metrics.buffering();
        PlaybackMetrics.Segments segments = metrics.segments();
        PlaybackMetrics.Buffer buffer = metrics.buffer();
        PlaybackMetrics.Scheduler scheduler = metrics.scheduler();
        java.util.List<Component> lines = new java.util.ArrayList<>();
        lines.add(Messages.text("studio.debug.header", Messages.arg("open", seconds(metrics.open()))));
        lines.add(Messages.text("studio.debug.buffering",
                Messages.arg("stalls", buffering.stalls()), Messages.arg("episodes", buffering.episodes()),
                Messages.arg("total", millis(buffering.total())),
                Messages.arg("longest", millis(buffering.longest()))));
        buffering.current().ifPresent(current -> lines.add(Messages.text(
                "studio.debug.buffering.current", Messages.arg("current", millis(current)))));
        lines.add(Messages.text("studio.debug.segments",
                Messages.arg("loads", segments.loads()), Messages.arg("fetched", segments.fetched()),
                Messages.arg("evictions", segments.evictions()),
                Messages.arg("reloads", segments.reloadsAfterEviction())));
        lines.add(Messages.text("studio.debug.timings",
                Messages.arg("load", window(segments.load().lastMinute())),
                Messages.arg("decode", window(segments.decode().lastMinute())),
                Messages.arg("insert", window(segments.insert().lastMinute()))));
        lines.add(Messages.text("studio.debug.buffer",
                Messages.arg("segments", buffer.residentSegments()),
                Messages.arg("frames", buffer.residentFrames()),
                Messages.arg("used", mebibytes(buffer.accountedBytes())),
                Messages.arg("budget", mebibytes(buffer.budgetBytes()))));
        lines.add(Messages.text("studio.debug.scheduler",
                Messages.arg("frames", scheduler.framesEmitted()),
                Messages.arg("rate", String.format(Locale.ROOT, "%.0f", scheduler.framesPerSecond())),
                Messages.arg("lag", millis(scheduler.lag())),
                Messages.arg("query", window(scheduler.query().lastTenSeconds()))));
        lines.add(Messages.text("studio.debug.outbound",
                Messages.arg("depth", metrics.outbound().depth()), Messages.arg("peak", metrics.outbound().peak()),
                Messages.arg("collections", metrics.gc().collections()),
                Messages.arg("pause", millis(metrics.gc().pause()))));
        return lines;
    }

    private static String window(PlaybackMetrics.Window window) {
        if (window.count() == 0) {
            return "-";
        }
        return "p50 " + millis(window.median()) + " p95 " + millis(window.p95()) + " max " + millis(window.max());
    }

    private static String millis(Duration duration) {
        return String.format(Locale.ROOT, "%.1f ms", duration.toNanos() / 1e6);
    }

    private static String seconds(Duration duration) {
        return String.format(Locale.ROOT, "%.1f s", duration.toNanos() / 1e9);
    }

    private static String mebibytes(long bytes) {
        return String.format(Locale.ROOT, "%.1f MiB", bytes / (1024.0 * 1024.0));
    }
}
