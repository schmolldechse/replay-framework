package dev.voldechse.replayframework.studio.viewer;

import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.replay.content.RecordedWorld;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Stream;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.generator.ChunkGenerator;

/**
 * Creates and deletes the empty worlds viewers watch replays in: one per
 * viewer and dimension, because a client applies chunks with the height of
 * its own dimension.
 *
 * <p>Viewer worlds are never saved. Folders left behind by a crash are
 * deleted when the plugin starts.</p>
 */
final class ViewerWorlds {

    static final String PREFIX = "replay-viewer-";

    private final Server server;
    private final Logger logger;
    private final Map<UUID, Map<World.Environment, World>> worlds = new ConcurrentHashMap<>();
    private final Map<UUID, String> baseNames = new ConcurrentHashMap<>();

    ViewerWorlds(Server server, Logger logger) {
        this.server = Objects.requireNonNull(server, "server");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    /**
     * Reserves the names of a viewer's worlds. The worlds themselves are
     * created when the playback asks for them, in the dimension of the
     * recorded world it shows. Runs on the server thread.
     */
    void reserve(UUID viewerId, ReplayId replayId) {
        String baseName = PREFIX + viewerId.toString().replace("-", "")
                + "-" + replayId.value().toString().replace("-", "");
        if (baseNames.putIfAbsent(viewerId, baseName) != null) {
            throw new IllegalStateException("Viewer already has viewer worlds: " + viewerId);
        }
    }

    /**
     * The viewer world that shows a recorded world: one per viewer and
     * dimension, created the first time it is needed. Runs on the server thread.
     */
    World forDimension(UUID viewerId, RecordedWorld recorded) {
        String baseName = baseNames.get(viewerId);
        if (baseName == null) {
            throw new IllegalStateException("Viewer has no viewer worlds: " + viewerId);
        }
        return worlds
                .computeIfAbsent(viewerId, ignored -> new ConcurrentHashMap<>())
                .computeIfAbsent(environmentOf(recorded), created -> createWorld(
                        baseName + "-" + created.name().toLowerCase(Locale.ROOT), created));
    }

    /** Whether a world is one of those in which this viewer watches the replay. */
    boolean owns(UUID viewerId, World world) {
        return worlds.getOrDefault(viewerId, Map.of()).containsValue(world);
    }

    /** Whether a world belongs to any viewer. */
    static boolean isViewerWorld(World world) {
        return world.getName().startsWith(PREFIX);
    }

    /** The environment of the dimension type a world was recorded in. */
    static World.Environment environmentOf(RecordedWorld recorded) {
        return switch (recorded.dimensionType()) {
            case "minecraft:overworld", "minecraft:overworld_caves" -> World.Environment.NORMAL;
            case "minecraft:the_nether" -> World.Environment.NETHER;
            case "minecraft:the_end" -> World.Environment.THE_END;
            default -> throw new IllegalArgumentException(
                    "Studio cannot create a viewer world for the dimension type " + recorded.dimensionType());
        };
    }

    /**
     * Unloads and deletes every viewer world of a viewer. Runs on the server
     * thread after the viewer left them.
     */
    void delete(UUID viewerId) {
        baseNames.remove(viewerId);
        Map<World.Environment, World> owned = worlds.remove(viewerId);
        if (owned == null) {
            return;
        }
        for (World world : owned.values()) {
            Path folder = world.getWorldFolder().toPath();
            if (server.getWorld(world.getUID()) != null && !server.unloadWorld(world, false)) {
                logger.warning("Viewer world " + world.getName()
                        + " could not be unloaded; it is deleted on the next start");
                continue;
            }
            deleteFolder(folder);
        }
    }

    /** Deletes viewer world folders that are not loaded, left behind by a crash. */
    void deleteLeftovers() {
        Path container = server.getWorldContainer().toPath();
        if (!Files.isDirectory(container)) {
            return;
        }
        try (Stream<Path> folders = Files.list(container)) {
            for (Path folder : folders.toList()) {
                String name = folder.getFileName().toString();
                if (name.startsWith(PREFIX) && Files.isDirectory(folder) && server.getWorld(name) == null) {
                    deleteFolder(folder);
                }
            }
        } catch (IOException failure) {
            logger.log(Level.WARNING, "Could not look for leftover viewer worlds", failure);
        }
    }

    private World createWorld(String name, World.Environment environment) {
        if (server.getWorld(name) != null) {
            throw new IllegalStateException("Viewer world name is already in use: " + name);
        }
        World world = new WorldCreator(name)
                .environment(environment)
                .generator(new EmptyGenerator())
                .generateStructures(false)
                .createWorld();
        if (world == null) {
            throw new IllegalStateException("Paper did not create the viewer world");
        }
        world.setAutoSave(false);
        return world;
    }

    private void deleteFolder(Path folder) {
        Path container = server.getWorldContainer().toPath().toAbsolutePath().normalize();
        Path normalized = folder.toAbsolutePath().normalize();
        if (!normalized.startsWith(container)
                || normalized.getFileName() == null
                || !normalized.getFileName().toString().startsWith(PREFIX)) {
            logger.warning("Refusing to delete " + normalized + ": not a viewer world folder");
            return;
        }
        try (Stream<Path> paths = Files.walk(normalized)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        } catch (IOException | RuntimeException failure) {
            logger.log(Level.WARNING, "Could not delete viewer world folder " + normalized.getFileName(), failure);
        }
    }

    /**
     * Generates no blocks. The server checks a viewer's movement against the
     * blocks of its viewer world, which the viewer never sees. Any terrain
     * there would stop the viewer at invisible walls.
     */
    private static final class EmptyGenerator extends ChunkGenerator {

        /** A fixed spawn, so Paper does not search the empty world for a safe one. */
        @Override
        public Location getFixedSpawnLocation(World world, java.util.Random random) {
            return new Location(world, 0.5, 64.0, 0.5);
        }
    }
}
