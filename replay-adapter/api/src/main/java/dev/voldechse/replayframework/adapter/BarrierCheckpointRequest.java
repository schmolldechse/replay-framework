package dev.voldechse.replayframework.adapter;

import dev.voldechse.replayframework.format.track.TrackKey;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * All per-track contributions requested for one checkpoint barrier. The
 * harness keeps one shared window for all tasks so their checkpoints describe
 * the same closing point.
 *
 * @param tasks the requested track contributions; no track appears twice
 */
public record BarrierCheckpointRequest(List<CheckpointTask> tasks) {

    /** Validates the task list and rejects duplicate track contributions. */
    public BarrierCheckpointRequest {
        tasks = List.copyOf(Objects.requireNonNull(tasks, "tasks"));
        Set<TrackKey> keys = new HashSet<>();
        for (CheckpointTask task : tasks) {
            Objects.requireNonNull(task, "tasks contains null");
            if (!keys.add(task.key())) {
                throw new IllegalArgumentException(
                        "duplicate checkpoint task for track " + task.key());
            }
        }
    }
}
