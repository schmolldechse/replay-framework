package dev.voldechse.replayframework.studio.command.subcommand;

import net.kyori.adventure.text.minimessage.translation.Argument;
import net.kyori.adventure.text.Component;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.voldechse.replayframework.api.diagnostics.RecordingIncidents;
import dev.voldechse.replayframework.api.playback.PlaybackMetrics;
import dev.voldechse.replayframework.api.playback.PlaybackSession;
import dev.voldechse.replayframework.studio.command.ReplayCommand;
import dev.voldechse.replayframework.studio.permission.StudioPermission;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Supplier;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * {@code /replay debug}: the measurements of the viewer's own playback
 * session; {@code /replay debug dump} writes them to
 * {@code plugins/ReplayStudio/diagnostics/<session>.json},
 * {@code /replay debug recording} shows the retries and packet errors of
 * recording, and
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
                .requires(ReplayCommand.permission(StudioPermission.DEBUG))
                .executes(this::executeShow)
                .then(Commands.literal("dump").executes(this::executeDump))
                .then(Commands.literal("recording").executes(this::executeRecording))
                .then(reports.buildSession());
    }

    private int executeShow(CommandContext<CommandSourceStack> command) throws CommandSyntaxException {
        PlaybackSession session = session(command);
        CommandSender sender = command.getSource().getSender();
        lines(session.metrics()).forEach(sender::sendMessage);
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
            sender.sendMessage(Component.translatable("replay-studio.debug.dump-written.message",
                    Argument.string("path", String.valueOf(target))));
        } catch (IOException | RuntimeException failure) {
            ReplayCommand.reportFailure(plugin, sender, "replay-studio.debug.dump-failed.error", failure);
        }
        return 1;
    }

    private int executeRecording(CommandContext<CommandSourceStack> command) throws CommandSyntaxException {
        RecordingIncidents incidents = ReplayCommand.requireContext(contextSupplier)
                .framework().diagnostics().recordingIncidents();
        CommandSender sender = command.getSource().getSender();
        sender.sendMessage(Component.translatable("replay-studio.debug.recording-incidents.message",
                Argument.string("leases", String.valueOf(incidents.leaseRenewalRetries())),
                Argument.string("markers", String.valueOf(incidents.markerWriteRetries())),
                Argument.string("publications", String.valueOf(incidents.publicationRetries())),
                Argument.string("packets", String.valueOf(incidents.captureFailures()))));
        incidents.last().ifPresent(last -> sender.sendMessage(Component.translatable(
                "replay-studio.debug.recording-last-incident.message",
                Argument.string("at", String.valueOf(last.at().truncatedTo(ChronoUnit.SECONDS))),
                Argument.string("kind", last.kind().name()),
                Argument.string("detail", last.detail()))));
        return 1;
    }

    private PlaybackSession session(CommandContext<CommandSourceStack> command) throws CommandSyntaxException {
        ReplayCommand.Context runtime = ReplayCommand.requireContext(contextSupplier);
        Player player = ReplayCommand.requirePlayer(command.getSource());
        return runtime.viewerEnvironment()
                .flatMap(environment -> environment.playback(player.getUniqueId()))
                .orElseThrow(() -> ReplayCommand.syntax("replay-studio.playback.none-active.error"));
    }

    static java.util.List<Component> lines(PlaybackMetrics metrics) {
        PlaybackMetrics.Buffering buffering = metrics.buffering();
        PlaybackMetrics.Segments segments = metrics.segments();
        PlaybackMetrics.Buffer buffer = metrics.buffer();
        PlaybackMetrics.Scheduler scheduler = metrics.scheduler();
        java.util.List<Component> lines = new java.util.ArrayList<>();
        lines.add(Component.translatable("replay-studio.debug.session-open-time.message",
                Argument.string("open", String.valueOf(seconds(metrics.open())))));
        lines.add(Component.translatable("replay-studio.debug.buffering-totals.message",
                Argument.string("stalls", String.valueOf(buffering.stalls())),
                Argument.string("episodes", String.valueOf(buffering.episodes())),
                Argument.string("total", String.valueOf(millis(buffering.total()))),
                Argument.string("longest", String.valueOf(millis(buffering.longest())))));
        buffering.current().ifPresent(current -> lines.add(Component.translatable("replay-studio.debug.buffering-current.message",
                Argument.string("current", String.valueOf(millis(current))))));
        lines.add(Component.translatable("replay-studio.debug.segment-counts.message",
                Argument.string("loads", String.valueOf(segments.loads())),
                Argument.string("fetched", String.valueOf(segments.fetched())),
                Argument.string("evictions", String.valueOf(segments.evictions())),
                Argument.string("reloads", String.valueOf(segments.reloadsAfterEviction()))));
        lines.add(Component.translatable("replay-studio.debug.segment-timings.message",
                Argument.string("load", String.valueOf(window(segments.load().lastMinute()))),
                Argument.string("decode", String.valueOf(window(segments.decode().lastMinute()))),
                Argument.string("insert", String.valueOf(window(segments.insert().lastMinute())))));
        lines.add(Component.translatable("replay-studio.debug.buffer-usage.message",
                Argument.string("segments", String.valueOf(buffer.residentSegments())),
                Argument.string("frames", String.valueOf(buffer.residentFrames())),
                Argument.string("used", String.valueOf(mebibytes(buffer.accountedBytes()))),
                Argument.string("budget", String.valueOf(mebibytes(buffer.budgetBytes())))));
        lines.add(Component.translatable("replay-studio.debug.scheduler.message",
                Argument.string("frames", String.valueOf(scheduler.framesEmitted())),
                Argument.string("rate", String.valueOf(String.format(Locale.ROOT, "%.0f", scheduler.framesPerSecond()))),
                Argument.string("lag", String.valueOf(millis(scheduler.lag()))),
                Argument.string("query", String.valueOf(window(scheduler.query().lastTenSeconds())))));
        lines.add(Component.translatable("replay-studio.debug.outbound-and-gc.message",
                Argument.string("depth", String.valueOf(metrics.outbound().depth())),
                Argument.string("peak", String.valueOf(metrics.outbound().peak())),
                Argument.string("collections", String.valueOf(metrics.gc().collections())),
                Argument.string("pause", String.valueOf(millis(metrics.gc().pause())))));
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
