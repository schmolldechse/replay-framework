package dev.voldechse.replayframework.example.diagnostics;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.logging.Level;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Who did what with diagnostics, one line each in
 * {@code plugins/ReplayExample/diagnostics/audit.log}. Keys and links are
 * never written.
 */
public final class DiagnosticsAuditLog {

    private final JavaPlugin plugin;

    /**
     * Creates the log of a plugin.
     *
     * @param plugin whose data directory holds the log
     */
    public DiagnosticsAuditLog(JavaPlugin plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
    }

    /**
     * Appends what a sender did, with the time; callable from any thread.
     *
     * @param sender who did it
     * @param what what was done, without keys or links
     */
    public void record(CommandSender sender, String what) {
        UUID senderId = sender instanceof Player player ? player.getUniqueId() : null;
        append(line(Instant.now(), sender.getName(), senderId, what));
    }

    /**
     * The line of an entry.
     *
     * @param time when it happened
     * @param sender name of who did it
     * @param senderId their ID; {@code null} without one
     * @param what what was done
     * @return the line
     */
    public static String line(Instant time, String sender, UUID senderId, String what) {
        return time + " sender=" + sender + (senderId == null ? "" : " uuid=" + senderId) + " " + what;
    }

    private synchronized void append(String line) {
        Path log = plugin.getDataFolder().toPath().resolve("diagnostics").resolve("audit.log");
        try {
            Files.createDirectories(log.getParent());
            Files.writeString(log, line + System.lineSeparator(),
                    StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException failure) {
            plugin.getLogger().log(Level.WARNING, "The diagnostics audit log cannot be written", failure);
        }
    }
}
