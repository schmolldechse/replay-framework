package dev.voldechse.replayframework.example.command.subcommand;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonPrimitive;
import com.google.gson.JsonSerializer;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.voldechse.replayframework.api.playback.PlaybackMetrics;
import dev.voldechse.replayframework.api.playback.PlaybackSession;
import dev.voldechse.replayframework.example.command.ReplayCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * {@code /replay debug}: the measurements of the viewer's own playback
 * session; {@code /replay debug dump} writes them to
 * {@code plugins/ReplayExample/diagnostics/<session>.json}.
 */
public final class ReplayDebugCommand {

    private static final Gson GSON = new GsonBuilder()
            .setPrettyPrinting()
            .disableHtmlEscaping()
            .registerTypeAdapter(Duration.class,
                    (JsonSerializer<Duration>) (duration, type, context) -> new JsonPrimitive(duration.toNanos()))
            .registerTypeAdapter(Optional.class,
                    (JsonSerializer<Optional<?>>) (optional, type, context) ->
                            optional.map(context::serialize).orElse(null))
            .create();

    private final JavaPlugin plugin;
    private final Supplier<ReplayCommand.Context> contextSupplier;

    public ReplayDebugCommand(JavaPlugin plugin, Supplier<ReplayCommand.Context> contextSupplier) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.contextSupplier = Objects.requireNonNull(contextSupplier, "contextSupplier");
    }

    public LiteralArgumentBuilder<CommandSourceStack> build() {
        return Commands.literal("debug")
                .requires(ReplayCommand.permission(ReplayCommand.DEBUG_PERMISSION))
                .executes(this::executeShow)
                .then(Commands.literal("dump").executes(this::executeDump));
    }

    private int executeShow(CommandContext<CommandSourceStack> command) throws CommandSyntaxException {
        PlaybackSession session = session(command);
        CommandSender sender = command.getSource().getSender();
        for (String line : lines(session.metrics())) {
            ReplayCommand.message(sender, line);
        }
        return 1;
    }

    private int executeDump(CommandContext<CommandSourceStack> command) throws CommandSyntaxException {
        PlaybackSession session = session(command);
        CommandSender sender = command.getSource().getSender();
        Map<String, Object> dump = new LinkedHashMap<>();
        dump.put("schema", 1);
        dump.put("capturedAt", Instant.now().toString());
        dump.put("session", session.id().value().toString());
        dump.put("replay", session.replayId().value().toString());
        dump.put("snapshot", session.snapshot());
        dump.put("metrics", session.metrics());
        Path target = plugin.getDataFolder().toPath()
                .resolve("diagnostics")
                .resolve(session.id().value() + ".json");
        try {
            Files.createDirectories(target.getParent());
            Files.writeString(target, GSON.toJson(dump), StandardCharsets.UTF_8);
            ReplayCommand.message(sender, "Playback diagnostics written to " + target);
        } catch (IOException | RuntimeException failure) {
            ReplayCommand.reportFailure(plugin, sender, "Playback diagnostics dump", failure);
        }
        return 1;
    }

    private PlaybackSession session(CommandContext<CommandSourceStack> command) throws CommandSyntaxException {
        ReplayCommand.Context runtime = ReplayCommand.requireContext(contextSupplier);
        Player player = ReplayCommand.requirePlayer(command.getSource());
        return runtime.viewerEnvironment()
                .flatMap(environment -> environment.playback(player.getUniqueId()))
                .orElseThrow(() -> ReplayCommand.syntax("The player has no active playback session"));
    }

    static java.util.List<String> lines(PlaybackMetrics metrics) {
        PlaybackMetrics.Buffering buffering = metrics.buffering();
        PlaybackMetrics.Segments segments = metrics.segments();
        PlaybackMetrics.Buffer buffer = metrics.buffer();
        PlaybackMetrics.Scheduler scheduler = metrics.scheduler();
        return java.util.List.of(
                "Playback diagnostics, open " + seconds(metrics.open()),
                "Buffering: " + buffering.stalls() + " stalls of " + buffering.episodes() + " episodes, "
                        + millis(buffering.total()) + " total, longest " + millis(buffering.longest())
                        + buffering.current().map(current -> ", now for " + millis(current)).orElse(""),
                "Segments: " + segments.loads() + " loads (" + segments.fetched() + " fetched), "
                        + segments.evictions() + " evictions, " + segments.reloadsAfterEviction()
                        + " reloads after eviction",
                "  load " + window(segments.load().lastMinute()) + ", decode " + window(segments.decode().lastMinute())
                        + ", insert " + window(segments.insert().lastMinute()),
                "Buffer: " + buffer.residentSegments() + " segments, " + buffer.residentFrames() + " frames, "
                        + mebibytes(buffer.accountedBytes()) + " of " + mebibytes(buffer.budgetBytes()),
                "Scheduler: " + scheduler.framesEmitted() + " frames sent, "
                        + String.format(Locale.ROOT, "%.0f", scheduler.framesPerSecond()) + "/s, lag "
                        + millis(scheduler.lag()) + ", query " + window(scheduler.query().lastTenSeconds()),
                "Outbound: " + metrics.outbound().depth() + " waiting, peak " + metrics.outbound().peak()
                        + "; GC: " + metrics.gc().collections() + " collections, " + millis(metrics.gc().pause()));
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
