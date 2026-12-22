package dev.voldechse.replayframework.adapter.paper.v26_3.checkpoint;

import dev.voldechse.replayframework.adapter.CapturePoint;
import dev.voldechse.replayframework.adapter.BarrierCheckpointRequest;
import dev.voldechse.replayframework.adapter.TrackTarget;
import dev.voldechse.replayframework.adapter.paper.checkpoint.CheckpointCoverage;
import dev.voldechse.replayframework.adapter.paper.checkpoint.CheckpointSnapshot;
import dev.voldechse.replayframework.adapter.paper.checkpoint.PacketBlueprint;
import dev.voldechse.replayframework.adapter.paper.checkpoint.SnapshotSource;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/** A fixed checkpoint snapshot with the version's real generator coverage. */
public final class Paper26_3TestSnapshotSource {

    private static final CapturePoint POINT = new CapturePoint(1L, 1L, 0);

    private Paper26_3TestSnapshotSource() {
    }

    /** A snapshot of the scene packets over a window that opens and closes at one point. */
    public static CheckpointSnapshot snapshot(List<PacketBlueprint> packets) {
        return snapshot(POINT, packets);
    }

    /** A snapshot of the scene packets over a window that opens and closes at the given point. */
    public static CheckpointSnapshot snapshot(CapturePoint point, List<PacketBlueprint> packets) {
        return new CheckpointSnapshot(
                point, point, List.of(new CheckpointSnapshot.Contribution(
                        new TrackTarget.World("minecraft:world"), new CheckpointSnapshot.ScenePackets(packets))));
    }

    public static SnapshotSource of(CheckpointSnapshot snapshot) {
        return new SnapshotSource() {
            @Override
            public CompletionStage<CheckpointSnapshot> snapshot(BarrierCheckpointRequest request) {
                return CompletableFuture.completedFuture(snapshot);
            }

            @Override
            public CheckpointCoverage coverage() {
                return Paper26_3CheckpointCoverage.COVERAGE;
            }
        };
    }
}
