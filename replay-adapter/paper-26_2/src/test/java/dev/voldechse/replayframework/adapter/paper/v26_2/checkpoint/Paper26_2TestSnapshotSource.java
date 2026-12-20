package dev.voldechse.replayframework.adapter.paper.v26_2.checkpoint;

import dev.voldechse.replayframework.adapter.BarrierCheckpointRequest;
import dev.voldechse.replayframework.adapter.CheckpointEncoder;
import dev.voldechse.replayframework.adapter.paper.checkpoint.CheckpointCoverage;
import dev.voldechse.replayframework.adapter.paper.checkpoint.CheckpointSnapshot;
import dev.voldechse.replayframework.adapter.paper.checkpoint.PacketBlueprint;
import dev.voldechse.replayframework.adapter.paper.checkpoint.SnapshotSource;
import dev.voldechse.replayframework.format.track.TrackKey;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/** A fixed checkpoint snapshot with the version's real generator coverage. */
public final class Paper26_2TestSnapshotSource {

    private static final CheckpointEncoder.CapturePoint POINT = new CheckpointEncoder.CapturePoint(1L, 1L, 0);
    private static final TrackKey WORLD_KEY = TrackKey.world("minecraft:world");

    private Paper26_2TestSnapshotSource() {
    }

    /** A snapshot of the scene packets over a window that opens and closes at one point. */
    public static CheckpointSnapshot snapshot(List<PacketBlueprint> packets) {
        return snapshot(POINT, packets);
    }

    /** A snapshot of the scene packets over a window that opens and closes at the given point. */
    public static CheckpointSnapshot snapshot(CheckpointEncoder.CapturePoint point, List<PacketBlueprint> packets) {
        return new CheckpointSnapshot(
                point, point, Map.of(WORLD_KEY, new CheckpointSnapshot.Scene(packets)));
    }

    public static SnapshotSource of(CheckpointSnapshot snapshot) {
        return new SnapshotSource() {
            @Override
            public CompletionStage<CheckpointSnapshot> snapshot(BarrierCheckpointRequest request) {
                return CompletableFuture.completedFuture(snapshot);
            }

            @Override
            public CheckpointCoverage coverage() {
                return Paper26_2CheckpointCoverage.COVERAGE;
            }
        };
    }
}
