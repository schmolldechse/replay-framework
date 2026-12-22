package dev.voldechse.replayframework.adapter.paper.v26_3.checkpoint;

import dev.voldechse.replayframework.adapter.capture.CapturePoint;
import dev.voldechse.replayframework.adapter.capture.TrackTarget;
import dev.voldechse.replayframework.adapter.checkpoint.BarrierCheckpointRequest;
import dev.voldechse.replayframework.adapter.paper.checkpoint.CheckpointCoverage;
import dev.voldechse.replayframework.adapter.paper.checkpoint.CheckpointSnapshot;
import dev.voldechse.replayframework.adapter.paper.checkpoint.ChunkRef;
import dev.voldechse.replayframework.adapter.paper.checkpoint.PacketBlueprint;
import dev.voldechse.replayframework.adapter.paper.checkpoint.SnapshotSource;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketCheckpointFamily;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.stream.Collectors;

/** A fixed checkpoint snapshot with the version's real generator coverage. */
public final class Paper26_3TestSnapshotSource {

    private static final String WORLD = "minecraft:world";
    private static final CapturePoint POINT = new CapturePoint(1L, 1L, 0);

    private Paper26_3TestSnapshotSource() {
    }

    /** A snapshot of the scene packets over a window that opens and closes at one point. */
    public static CheckpointSnapshot snapshot(List<PacketBlueprint> packets) {
        return snapshot(POINT, packets);
    }

    /**
     * A snapshot over a window that opens and closes at the given point. The
     * packets of chunks and block entities are those of chunk (0, 0).
     */
    public static CheckpointSnapshot snapshot(CapturePoint point, List<PacketBlueprint> packets) {
        Map<Boolean, List<PacketBlueprint>> byTerrain = packets.stream().collect(Collectors.partitioningBy(
                packet -> packet.family() == PacketCheckpointFamily.CHUNK_LIGHT
                        || packet.family() == PacketCheckpointFamily.BLOCK_ENTITY));
        List<CheckpointSnapshot.Contribution> contributions = new ArrayList<>();
        contributions.add(new CheckpointSnapshot.Contribution(
                new TrackTarget.World(WORLD), new CheckpointSnapshot.ScenePackets(byTerrain.get(false))));
        if (!byTerrain.get(true).isEmpty()) {
            contributions.add(new CheckpointSnapshot.Contribution(
                    new TrackTarget.Terrain(WORLD),
                    new CheckpointSnapshot.ChunkPackets(List.of(new CheckpointSnapshot.ChunkPackets.Chunk(
                            new ChunkRef(WORLD, 0, 0), byTerrain.get(true))))));
        }
        return new CheckpointSnapshot(point, point, contributions);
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
