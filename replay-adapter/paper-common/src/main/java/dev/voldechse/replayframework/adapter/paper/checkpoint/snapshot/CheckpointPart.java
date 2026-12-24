package dev.voldechse.replayframework.adapter.paper.checkpoint.snapshot;

import dev.voldechse.replayframework.adapter.capture.Coverage;
import dev.voldechse.replayframework.adapter.capture.TrackTarget;
import dev.voldechse.replayframework.adapter.checkpoint.CheckpointTask;
import dev.voldechse.replayframework.adapter.paper.checkpoint.CheckpointSnapshot;
import dev.voldechse.replayframework.adapter.paper.checkpoint.CheckpointSnapshot.ChunkPackets;
import dev.voldechse.replayframework.adapter.paper.checkpoint.CheckpointSnapshot.Contribution;
import dev.voldechse.replayframework.adapter.paper.checkpoint.CheckpointSnapshot.ScenePackets;
import dev.voldechse.replayframework.adapter.paper.checkpoint.CheckpointSnapshot.StatePackets;
import dev.voldechse.replayframework.adapter.paper.checkpoint.ChunkRef;
import dev.voldechse.replayframework.adapter.paper.checkpoint.PacketBlueprint;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * One track type's share of a checkpoint while its window is open.
 *
 * <p>The {@link CheckpointSnapshotter} drives every part the same way and
 * knows none of them: it opens the parts, hands each the chunks as it reads
 * them, and collects what they contribute. A track type with state of its own
 * adds a {@link CheckpointTask} and the part that reads it. Everything runs
 * on the server thread.</p>
 */
abstract class CheckpointPart {

    /** The part that reads a task. */
    static CheckpointPart of(CheckpointTask task) {
        return switch (task) {
            case CheckpointTask.Global global -> new GlobalPart(global);
            case CheckpointTask.Terrain _ -> new TerrainPart();
            case CheckpointTask.Worlds _ -> new WorldPart();
            case CheckpointTask.Subjects subjects -> new SubjectPart(subjects);
            case CheckpointTask.Containers _ -> new ContainerPart();
        };
    }

    /** Whether the part needs the chunks of the checkpoint. If no part does, no chunks are read. */
    boolean readsChunks() {
        return false;
    }

    /**
     * Reads at the opening point what cannot be spread over ticks.
     *
     * @param world the version's reading of the world
     * @param coverage what the checkpoint covers
     * @param chunks the chunks the checkpoint reads, by world
     */
    void open(DetachedWorld world, Coverage coverage, Map<String, List<ChunkRef>> chunks) {
    }

    /** Takes the part's share of one chunk. */
    void chunk(ChunkRef chunk, DetachedWorld.ChunkState state) {
    }

    /** What the part read, one contribution per track. */
    abstract List<Contribution> contributions();

    /** The tab list, the scoreboard and what else applies in every world. */
    private static final class GlobalPart extends CheckpointPart {
        private final CheckpointTask.Global task;
        private List<PacketBlueprint> packets = List.of();

        private GlobalPart(CheckpointTask.Global task) {
            this.task = task;
        }

        @Override
        void open(DetachedWorld world, Coverage coverage, Map<String, List<ChunkRef>> chunks) {
            packets = world.globalPackets(coverage, task.scoreboard());
        }

        @Override
        List<Contribution> contributions() {
            return List.of(new Contribution(new TrackTarget.Global(), new ScenePackets(packets)));
        }
    }

    /** The chunks of each world. */
    private static final class TerrainPart extends CheckpointPart {
        private final Map<String, List<ChunkPackets.Chunk>> chunks = new TreeMap<>();

        @Override
        boolean readsChunks() {
            return true;
        }

        @Override
        void chunk(ChunkRef chunk, DetachedWorld.ChunkState state) {
            chunks.computeIfAbsent(chunk.worldKey(), _ -> new ArrayList<>())
                    .add(new ChunkPackets.Chunk(chunk, state.packets()));
        }

        @Override
        List<Contribution> contributions() {
            List<Contribution> contributions = new ArrayList<>();
            chunks.forEach((world, read) -> contributions.add(
                    new Contribution(new TrackTarget.Terrain(world), new ChunkPackets(read))));
            return contributions;
        }
    }

    /** The values and entities of each world. */
    private static final class WorldPart extends CheckpointPart {
        private final Map<String, List<PacketBlueprint>> packets = new TreeMap<>();

        /** The entities it takes are those in the chunks of the checkpoint. */
        @Override
        boolean readsChunks() {
            return true;
        }

        @Override
        void open(DetachedWorld world, Coverage coverage, Map<String, List<ChunkRef>> chunks) {
            chunks.forEach((key, refs) -> packets.put(key, world.worldPackets(coverage, key, refs)));
        }

        @Override
        List<Contribution> contributions() {
            List<Contribution> contributions = new ArrayList<>();
            packets.forEach((world, scene) -> contributions.add(
                    new Contribution(new TrackTarget.World(world), new ScenePackets(scene))));
            return contributions;
        }
    }

    /** The complete state of the subjects the recording keeps when the checkpoint opens. */
    private static final class SubjectPart extends CheckpointPart {
        private final CheckpointTask.Subjects task;
        private List<CheckpointSnapshot.Subject> states = List.of();

        private SubjectPart(CheckpointTask.Subjects task) {
            this.task = task;
        }

        @Override
        void open(DetachedWorld world, Coverage coverage, Map<String, List<ChunkRef>> chunks) {
            states = world.subjectPackets(task.kept().get());
        }

        @Override
        List<Contribution> contributions() {
            return states.stream()
                    .map(state -> new Contribution(
                            new TrackTarget.Subject(state.subject()), new StatePackets(state.packets())))
                    .toList();
        }
    }

    /** The contents of the containers of each world. */
    private static final class ContainerPart extends CheckpointPart {
        private final Map<String, List<Object>> packets = new TreeMap<>();

        @Override
        boolean readsChunks() {
            return true;
        }

        @Override
        void chunk(ChunkRef chunk, DetachedWorld.ChunkState state) {
            packets.computeIfAbsent(chunk.worldKey(), _ -> new ArrayList<>()).addAll(state.blockStates());
        }

        @Override
        List<Contribution> contributions() {
            List<Contribution> contributions = new ArrayList<>();
            packets.forEach((world, contents) -> contributions.add(
                    new Contribution(new TrackTarget.Container(world), new StatePackets(contents))));
            return contributions;
        }
    }
}
