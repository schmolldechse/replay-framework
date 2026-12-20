package dev.voldechse.replayframework.core.tracks;

import dev.voldechse.replayframework.adapter.BarrierCheckpointRequest;
import dev.voldechse.replayframework.adapter.CheckpointTask;
import dev.voldechse.replayframework.api.recording.CuboidRegion;
import dev.voldechse.replayframework.api.recording.RecordingScope;
import dev.voldechse.replayframework.api.recording.ScoreboardSource;
import dev.voldechse.replayframework.format.track.TrackSubject;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Builds the checkpoint tasks of one barrier from the recording's watch
 * coverage and kept subjects. The resulting tasks are typed per track area;
 * the adapter receives only the inputs of each task and returns separate
 * contributions per track key.
 */
public final class CheckpointPlanner {

    private CheckpointPlanner() {
    }

    /**
     * The tasks of all track kinds that may have content at the barrier. The
     * global track always exists; world and block-state tasks are requested for
     * every world of the coverage; subject tasks for the subjects the watch
     * currently keeps. A task whose snapshot has no content creates no track.
     *
     * @param scope the watch coverage at the barrier
     * @param scoreboard the scoreboard configured for the recording
     * @param subjects supplies the subjects the watch keeps
     */
    public static BarrierCheckpointRequest request(
            RecordingScope scope, ScoreboardSource scoreboard, Supplier<Set<TrackSubject>> subjects) {
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(scoreboard, "scoreboard");
        Objects.requireNonNull(subjects, "subjects");
        List<CheckpointTask> tasks = new ArrayList<>();
        tasks.add(new CheckpointTask.Global(scope, scoreboard));
        Set<String> worlds = new LinkedHashSet<>();
        scope.worlds().forEach(key -> worlds.add(key.asString()));
        for (CuboidRegion region : scope.regions()) {
            worlds.add(region.world().asString());
        }
        for (String world : worlds) {
            tasks.add(new CheckpointTask.World(world, scope));
            tasks.add(new CheckpointTask.BlockState(world, scope));
        }
        for (TrackSubject subject : subjects.get()) {
            tasks.add(new CheckpointTask.Subject(subject, scope, subjects));
        }
        return new BarrierCheckpointRequest(tasks);
    }
}
