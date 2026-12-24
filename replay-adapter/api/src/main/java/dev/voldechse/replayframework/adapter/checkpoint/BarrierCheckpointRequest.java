package dev.voldechse.replayframework.adapter.checkpoint;

import dev.voldechse.replayframework.adapter.capture.Coverage;
import dev.voldechse.replayframework.api.recording.ChunkLoadingPolicy;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * The checkpoint of one barrier. All tasks share its window, so their
 * contributions describe the same point.
 *
 * @param coverage what the recording sees, the checkpoint holds this and no more
 * @param chunkLoading whether missing chunks of the coverage are loaded for the checkpoint
 * @param tasks one task per track type
 */
public record BarrierCheckpointRequest(
        Coverage coverage, ChunkLoadingPolicy chunkLoading, List<CheckpointTask> tasks) {

    /** Validates that no track type is asked twice. */
    public BarrierCheckpointRequest {
        Objects.requireNonNull(coverage, "coverage");
        Objects.requireNonNull(chunkLoading, "chunkLoading");
        tasks = List.copyOf(Objects.requireNonNull(tasks, "tasks"));
        Set<Class<?>> types = new HashSet<>();
        for (CheckpointTask task : tasks) {
            if (!types.add(task.getClass())) {
                throw new IllegalArgumentException("duplicate checkpoint task: " + task);
            }
        }
    }
}
