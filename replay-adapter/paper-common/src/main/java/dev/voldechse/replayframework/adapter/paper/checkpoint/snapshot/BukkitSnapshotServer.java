package dev.voldechse.replayframework.adapter.paper.checkpoint.snapshot;

import dev.voldechse.replayframework.adapter.paper.checkpoint.ChunkRef;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import net.kyori.adventure.key.Key;
import org.bukkit.Chunk;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.plugin.java.JavaPlugin;

/** The Paper server behind a {@link CheckpointSnapshotter}. */
public final class BukkitSnapshotServer implements SnapshotServer {

    private final JavaPlugin owner;
    private final Server server;

    public BukkitSnapshotServer(JavaPlugin owner) {
        this.owner = Objects.requireNonNull(owner, "owner");
        this.server = Objects.requireNonNull(owner.getServer(), "owner.server");
    }

    /**
     * A task scheduled without delay runs in the same tick when the scheduler
     * is already running tasks, so a task that reschedules itself would never
     * yield the tick. One tick of delay does.
     */
    @Override
    public void nextTick(Runnable task) {
        server.getScheduler().runTaskLater(owner, task, 1L);
    }

    @Override
    public List<String> worldKeys() {
        return server.getWorlds().stream().map(world -> world.getKey().toString()).toList();
    }

    @Override
    public List<ChunkRef> loadedChunks(String worldKey) {
        List<ChunkRef> chunks = new ArrayList<>();
        for (Chunk chunk : world(worldKey).getLoadedChunks()) {
            chunks.add(new ChunkRef(worldKey, chunk.getX(), chunk.getZ()));
        }
        return chunks;
    }

    @Override
    public CompletionStage<Void> hold(String worldKey, List<ChunkRef> chunks) {
        World world = world(worldKey);
        List<CompletableFuture<Chunk>> loads = new ArrayList<>(chunks.size());
        for (ChunkRef chunk : chunks) {
            world.addPluginChunkTicket(chunk.x(), chunk.z(), owner);
            loads.add(world.getChunkAtAsync(chunk.x(), chunk.z(), true));
        }
        return CompletableFuture.allOf(loads.toArray(CompletableFuture[]::new));
    }

    @Override
    public void release(String worldKey, List<ChunkRef> chunks) {
        World world = world(worldKey);
        for (ChunkRef chunk : chunks) {
            world.removePluginChunkTicket(chunk.x(), chunk.z(), owner);
        }
    }

    private World world(String worldKey) {
        return Objects.requireNonNull(server.getWorld(Key.key(worldKey)), "Paper world " + worldKey);
    }
}
