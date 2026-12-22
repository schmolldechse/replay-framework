package dev.voldechse.replayframework.adapter.paper.checkpoint.snapshot;

import dev.voldechse.replayframework.adapter.paper.checkpoint.ChunkRef;
import java.util.List;
import java.util.concurrent.CompletionStage;

/** The server a {@link CheckpointSnapshotter} runs on: its thread and its worlds. */
public interface SnapshotServer {

    /** Runs the task on the server thread in a later tick, never in the one that is running. */
    void nextTick(Runnable task);

    /** The keys of the loaded worlds. */
    List<String> worldKeys();

    /** The loaded chunks of a world. */
    List<ChunkRef> loadedChunks(String worldKey);

    /**
     * Keeps the chunks loaded, generating missing ones, until they are
     * {@link #release released}.
     *
     * @return a stage that completes when every chunk is loaded
     */
    CompletionStage<Void> hold(String worldKey, List<ChunkRef> chunks);

    /** Lets go of chunks that {@link #hold} kept loaded. */
    void release(String worldKey, List<ChunkRef> chunks);
}
