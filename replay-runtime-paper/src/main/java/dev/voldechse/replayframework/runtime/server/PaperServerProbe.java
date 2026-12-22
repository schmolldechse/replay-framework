package dev.voldechse.replayframework.runtime.server;

import com.destroystokyo.paper.event.server.ServerTickEndEvent;
import dev.voldechse.replayframework.core.diagnostics.ServerProbe;
import java.util.Arrays;
import java.util.Objects;
import java.util.OptionalInt;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Server probe of a Paper server: tick durations from the tick end event,
 * and entity, chunk and player counts sampled once per second.
 *
 * <p>The tick history covers the last {@value #HISTORY_TICKS} ticks, so a
 * recording window can be measured up to two minutes after it ended. Ticks
 * are written on the server thread and read by recording writers.</p>
 */
public final class PaperServerProbe implements ServerProbe, Listener {

    private static final int HISTORY_TICKS = 2_400;
    private static final long COUNT_INTERVAL_TICKS = 20L;

    private final ServerInfo info;
    private final long[] tickEnds = new long[HISTORY_TICKS];
    private final long[] tickDurations = new long[HISTORY_TICKS];
    private int written;
    private volatile Counts counts;

    /**
     * Creates the probe and starts it on the server thread.
     *
     * @param plugin the runtime plugin; the probe stops with it
     */
    public PaperServerProbe(JavaPlugin plugin) {
        Objects.requireNonNull(plugin, "plugin");
        this.info = new ServerInfo(
                plugin.getPluginMeta().getVersion(),
                Bukkit.getMinecraftVersion(),
                Bukkit.getName() + " " + Bukkit.getVersion());
        Bukkit.getScheduler().runTask(plugin, () -> {
            Bukkit.getPluginManager().registerEvents(this, plugin);
            Bukkit.getScheduler().runTaskTimer(plugin, this::sampleCounts, 0L, COUNT_INTERVAL_TICKS);
        });
    }

    @Override
    public ServerInfo info() {
        return info;
    }

    @Override
    public LoadSample load(long fromNanoTime, long toNanoTime) {
        long[] durations;
        synchronized (this) {
            int available = Math.min(written, HISTORY_TICKS);
            durations = new long[available];
            int count = 0;
            for (int offset = 0; offset < available; offset++) {
                int slot = Math.floorMod(written - 1 - offset, HISTORY_TICKS);
                long end = tickEnds[slot];
                if (end < fromNanoTime) {
                    break;
                }
                if (end < toNanoTime) {
                    durations[count++] = tickDurations[slot];
                }
            }
            durations = Arrays.copyOf(durations, count);
        }
        Counts latest = counts;
        if (latest == null) {
            return new LoadSample(durations, OptionalInt.empty(), OptionalInt.empty(), OptionalInt.empty());
        }
        return new LoadSample(durations, OptionalInt.of(latest.entities()),
                OptionalInt.of(latest.chunks()), OptionalInt.of(latest.players()));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    void onTickEnd(ServerTickEndEvent event) {
        long durationNanos = (long) (event.getTickDuration() * 1_000_000.0);
        long now = System.nanoTime();
        synchronized (this) {
            int slot = Math.floorMod(written, HISTORY_TICKS);
            tickEnds[slot] = now;
            tickDurations[slot] = durationNanos;
            written++;
        }
    }

    private void sampleCounts() {
        int entities = 0;
        int chunks = 0;
        for (World world : Bukkit.getWorlds()) {
            entities += world.getEntityCount();
            chunks += world.getChunkCount();
        }
        counts = new Counts(entities, chunks, Bukkit.getOnlinePlayers().size());
    }

    private record Counts(int entities, int chunks, int players) {
    }
}
