package dev.voldechse.replayframework.runtime.server;

import dev.voldechse.replayframework.core.recording.track.WorldDimensions;
import dev.voldechse.replayframework.format.track.type.WorldDimension;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.event.world.WorldUnloadEvent;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * The dimensions of the server's worlds, read on the server thread when a
 * world loads and handed to the recording's writer thread from a snapshot,
 * so the writer never touches the server's worlds.
 */
public final class PaperWorldDimensions implements WorldDimensions, Listener {

    private final Map<String, WorldDimension> dimensions = new ConcurrentHashMap<>();

    /**
     * Reads the loaded worlds and follows the loading and unloading of others.
     * Runs on the server thread.
     */
    public PaperWorldDimensions(JavaPlugin plugin) {
        Objects.requireNonNull(plugin, "plugin");
        plugin.getServer().getWorlds().forEach(this::remember);
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
    }

    @Override
    public Optional<WorldDimension> of(String world) {
        return Optional.ofNullable(dimensions.get(Objects.requireNonNull(world, "world")));
    }

    /** The dimension of a live world, as a recording stores it. */
    public static WorldDimension of(World world) {
        return new WorldDimension(
                typeOf(world.getEnvironment()),
                world.getMinHeight(),
                world.getMaxHeight() - world.getMinHeight());
    }

    /** The dimension type of a world's environment. */
    public static String typeOf(World.Environment environment) {
        return switch (environment) {
            case NORMAL -> "minecraft:overworld";
            case NETHER -> "minecraft:the_nether";
            case THE_END -> "minecraft:the_end";
            case CUSTOM -> "minecraft:custom";
        };
    }

    @EventHandler(priority = EventPriority.MONITOR)
    void onLoad(WorldLoadEvent event) {
        remember(event.getWorld());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    void onUnload(WorldUnloadEvent event) {
        if (!event.isCancelled()) {
            dimensions.remove(event.getWorld().getKey().asString());
        }
    }

    private void remember(World world) {
        dimensions.put(world.getKey().asString(), of(world));
    }
}
