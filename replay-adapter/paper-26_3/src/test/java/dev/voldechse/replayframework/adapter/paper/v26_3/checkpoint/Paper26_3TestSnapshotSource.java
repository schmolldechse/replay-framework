package dev.voldechse.replayframework.adapter.paper.v26_3.checkpoint;

import dev.voldechse.replayframework.adapter.CheckpointEncoder;
import dev.voldechse.replayframework.adapter.paper.checkpoint.CheckpointCoverage;
import dev.voldechse.replayframework.adapter.paper.checkpoint.CheckpointSnapshot;
import dev.voldechse.replayframework.adapter.paper.checkpoint.SnapshotSource;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/** A fixed checkpoint snapshot with the version's real generator coverage. */
public final class Paper26_3TestSnapshotSource {

    private Paper26_3TestSnapshotSource() {
    }

    public static SnapshotSource of(CheckpointSnapshot snapshot) {
        return new SnapshotSource() {
            @Override
            public CompletionStage<CheckpointSnapshot> snapshot(CheckpointEncoder.CheckpointRequest request) {
                return CompletableFuture.completedFuture(snapshot);
            }

            @Override
            public CheckpointCoverage coverage() {
                return Paper26_3CheckpointCoverage.COVERAGE;
            }
        };
    }
}
