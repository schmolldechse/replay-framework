package dev.voldechse.replayframework.adapter;

import dev.voldechse.replayframework.api.recording.RecordingScope;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * The checkpoint of one barrier. All tasks share its window, so their
 * contributions describe the same point.
 *
 * @param scope what the checkpoint covers
 * @param tasks one task per track type
 */
public record BarrierCheckpointRequest(RecordingScope scope, List<CheckpointTask> tasks) {

    /** Validates that no track type is asked twice. */
    public BarrierCheckpointRequest {
        Objects.requireNonNull(scope, "scope");
        tasks = List.copyOf(Objects.requireNonNull(tasks, "tasks"));
        Set<Class<?>> types = new HashSet<>();
        for (CheckpointTask task : tasks) {
            if (!types.add(task.getClass())) {
                throw new IllegalArgumentException("duplicate checkpoint task: " + task);
            }
        }
    }
}
