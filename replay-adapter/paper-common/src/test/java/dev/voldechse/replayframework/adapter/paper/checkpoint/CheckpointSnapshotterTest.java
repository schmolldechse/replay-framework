package dev.voldechse.replayframework.adapter.paper.checkpoint;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.BarrierCheckpointRequest;
import dev.voldechse.replayframework.adapter.CheckpointEncoder.CapturePoint;
import dev.voldechse.replayframework.adapter.CheckpointTask;
import dev.voldechse.replayframework.api.recording.BlockPosition;
import dev.voldechse.replayframework.api.recording.ChunkLoadingPolicy;
import dev.voldechse.replayframework.api.recording.CuboidRegion;
import dev.voldechse.replayframework.api.recording.RecordingScope;
import dev.voldechse.replayframework.api.recording.ScoreboardSource;
import dev.voldechse.replayframework.format.track.TrackKey;
import dev.voldechse.replayframework.format.track.TrackSubject;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicLong;
import net.kyori.adventure.key.Key;
import org.junit.jupiter.api.Test;

/** The snapshotter spreads a checkpoint's chunks over ticks within a budget, whichever recording asked. */
class CheckpointSnapshotterTest {

    private static final String WORLD = "minecraft:overworld";

    private final FakeServer server = new FakeServer();
    private final FakeWorld world = new FakeWorld(server);
    private final AtomicLong sequence = new AtomicLong();

    @Test
    void readsAsManyChunksPerTickAsTheBudgetLetsThrough() {
        server.loaded(10);
        CheckpointSnapshotter snapshotter = snapshotter(3);

        CompletableFuture<CheckpointSnapshot> snapshot = snapshotter.snapshot(worldRequest()).toCompletableFuture();

        server.tick();
        assertFalse(snapshot.isDone());
        assertEquals(3, world.chunks.size(), "three chunks used the budget of the first tick");
        server.tick();
        server.tick();
        assertFalse(snapshot.isDone());
        assertEquals(9, world.chunks.size());
        server.tick();
        CheckpointSnapshot done = snapshot.join();

        assertEquals(10, world.chunks.size());
        assertEquals(1, world.opened, "what cannot be spread is detached once");
        assertEquals(world.chunks.stream().sorted(ChunkRef.ORDER).toList(), world.chunks, "in checkpoint order");
        CheckpointSnapshot.Scene scene = (CheckpointSnapshot.Scene) done.tracks().get(TrackKey.world(WORLD));
        assertEquals(10, scene.packets().stream().filter(p -> p.targetKey().startsWith("chunk:")).count());
        assertTrue(done.opening().sequence() < done.closing().sequence(), "the window closes after it opened");
        assertEquals(0, server.pending(), "nothing is left to do, so nothing is scheduled");
    }

    @Test
    void servesTheRequestsOfSeveralRecordingsInTheOrderTheyCameIn() {
        server.loaded(6);
        CheckpointSnapshotter snapshotter = snapshotter(3);

        CompletableFuture<CheckpointSnapshot> first = snapshotter.snapshot(worldRequest()).toCompletableFuture();
        CompletableFuture<CheckpointSnapshot> second = snapshotter.snapshot(worldRequest()).toCompletableFuture();

        server.tick();
        server.tick();
        assertTrue(first.isDone(), "the first request finished before the second began");
        assertFalse(second.isDone());
        assertEquals(1, world.opened);
        server.tick();
        server.tick();
        assertTrue(second.isDone());
        assertEquals(2, world.opened);
    }

    @Test
    void takesTheLoadedChunksOfTheScopesRegionsOnly() {
        server.loaded(6); // chunks (0,0) (1,0) (0,1) (1,1) (0,2) (1,2)
        RecordingScope scope = RecordingScope.builder()
                .addRegion(new CuboidRegion(Key.key(WORLD), new BlockPosition(0, 0, 0), new BlockPosition(15, 255, 31)))
                .build();
        CheckpointSnapshotter snapshotter = snapshotter(100);

        CompletableFuture<CheckpointSnapshot> snapshot =
                snapshotter.snapshot(new BarrierCheckpointRequest(List.of(new CheckpointTask.World(WORLD, scope))))
                        .toCompletableFuture();
        server.tick();

        assertEquals(List.of(new ChunkRef(WORLD, 0, 0), new ChunkRef(WORLD, 0, 1)), world.chunks);
        CheckpointSnapshot.Scene scene = (CheckpointSnapshot.Scene) snapshot.join().tracks().get(TrackKey.world(WORLD));
        assertEquals(2, scene.packets().size());
    }

    @Test
    void leavesOutAChunkThatUnloadedMeanwhile() {
        server.loaded(4);
        world.unloaded.add(new ChunkRef(WORLD, 1, 0));

        CheckpointSnapshot snapshot = run(snapshotter(100));

        CheckpointSnapshot.Scene scene = (CheckpointSnapshot.Scene) snapshot.tracks().get(TrackKey.world(WORLD));
        assertEquals(3, scene.packets().stream().filter(p -> p.targetKey().startsWith("chunk:")).count());
    }

    @Test
    void waitsForTheChunksOfAPreloadingScopeAndLetsGoOfThem() {
        CheckpointSnapshotter snapshotter = snapshotter(100);
        RecordingScope scope = RecordingScope.builder()
                .addRegion(new CuboidRegion(Key.key(WORLD), new BlockPosition(0, 0, 0), new BlockPosition(31, 255, 15)))
                .chunkLoadingPolicy(ChunkLoadingPolicy.PRELOAD_SCOPE)
                .build();
        CompletableFuture<Void> loaded = new CompletableFuture<>();
        server.holdResult = loaded;

        CompletableFuture<CheckpointSnapshot> snapshot =
                snapshotter.snapshot(new BarrierCheckpointRequest(List.of(new CheckpointTask.World(WORLD, scope))))
                        .toCompletableFuture();
        server.tick();
        server.tick();

        assertFalse(snapshot.isDone(), "the chunks are still loading");
        assertEquals(0, world.opened);
        assertEquals(List.of(), server.released);

        loaded.complete(null);
        server.tick();

        CheckpointSnapshot.Scene scene = (CheckpointSnapshot.Scene) snapshot.join().tracks().get(TrackKey.world(WORLD));
        assertEquals(2, scene.packets().stream().filter(p -> p.targetKey().startsWith("chunk:")).count());
        assertEquals(List.of(new ChunkRef(WORLD, 0, 0), new ChunkRef(WORLD, 1, 0)), server.released);
    }

    @Test
    void failsTheSnapshotAndLetsGoOfItsChunksWhenTheWorldFails() {
        CheckpointSnapshotter snapshotter = snapshotter(100);
        RecordingScope scope = RecordingScope.builder()
                .addRegion(new CuboidRegion(Key.key(WORLD), new BlockPosition(0, 0, 0), new BlockPosition(15, 255, 15)))
                .chunkLoadingPolicy(ChunkLoadingPolicy.PRELOAD_SCOPE)
                .build();
        world.failOpening = true;

        CompletableFuture<CheckpointSnapshot> snapshot =
                snapshotter.snapshot(new BarrierCheckpointRequest(List.of(new CheckpointTask.World(WORLD, scope))))
                        .toCompletableFuture();
        server.tick();
        server.tick();

        CompletionException failure = assertThrows(CompletionException.class, snapshot::join);
        assertEquals("opening failed", failure.getCause().getMessage());
        assertEquals(List.of(new ChunkRef(WORLD, 0, 0)), server.released);
    }

    @Test
    void closingFailsWhatIsStillBeingTaken() {
        server.loaded(10);
        CheckpointSnapshotter snapshotter = snapshotter(3);
        CompletableFuture<CheckpointSnapshot> snapshot = snapshotter.snapshot(worldRequest()).toCompletableFuture();
        server.tick();

        snapshotter.close();

        assertThrows(CompletionException.class, snapshot::join);
        assertThrows(CompletionException.class, () -> snapshotter.snapshot(worldRequest()).toCompletableFuture().join());
    }

    @Test
    void keepsGlobalAndSubjectContributionsSeparate() {
        CheckpointSnapshotter snapshotter = snapshotter(100);
        TrackSubject subject = TrackSubject.player(java.util.UUID.randomUUID());
        BarrierCheckpointRequest request = new BarrierCheckpointRequest(List.of(
                new CheckpointTask.Global(RecordingScope.builder().build(), ScoreboardSource.mainBoard()),
                new CheckpointTask.Subject(subject, RecordingScope.builder().build(), () -> Set.of(subject))));
        CompletableFuture<CheckpointSnapshot> snapshot = snapshotter.snapshot(request).toCompletableFuture();
        server.tick();

        CheckpointSnapshot done = snapshot.join();
        assertTrue(done.tracks().get(TrackKey.global()) instanceof CheckpointSnapshot.Scene);
        assertTrue(done.tracks().get(TrackKey.subject(subject)) instanceof CheckpointSnapshot.Subjects);
        assertFalse(done.tracks().containsKey(TrackKey.blockState(WORLD)));
    }

    private CheckpointSnapshot run(CheckpointSnapshotter snapshotter) {
        CompletableFuture<CheckpointSnapshot> snapshot = snapshotter.snapshot(worldRequest()).toCompletableFuture();
        for (int tick = 0; tick < 50 && !snapshot.isDone(); tick++) {
            server.tick();
        }
        return snapshot.join();
    }

    private CheckpointSnapshotter snapshotter(int chunksPerTick) {
        // Every chunk costs one millisecond of the fake clock.
        return new CheckpointSnapshotter(
                world,
                server,
                () -> new CapturePoint(world.clock.get(), 1L, (int) sequence.getAndIncrement()),
                Duration.ofMillis(chunksPerTick),
                world.clock::get);
    }

    private static BarrierCheckpointRequest worldRequest() {
        return new BarrierCheckpointRequest(List.of(
                new CheckpointTask.World(WORLD, RecordingScope.builder().build())));
    }

    private static final class FakeServer implements SnapshotServer {
        private final Queue<Runnable> tasks = new ArrayDeque<>();
        private final List<ChunkRef> loaded = new ArrayList<>();
        private final List<ChunkRef> released = new ArrayList<>();
        private CompletableFuture<Void> holdResult = CompletableFuture.completedFuture(null);

        void loaded(int count) {
            for (int index = 0; index < count; index++) {
                loaded.add(new ChunkRef(WORLD, index % 2, index / 2));
            }
        }

        void tick() {
            List<Runnable> due = new ArrayList<>(tasks);
            tasks.clear();
            due.forEach(Runnable::run);
        }

        int pending() {
            return tasks.size();
        }

        @Override
        public void nextTick(Runnable task) {
            tasks.add(task);
        }

        @Override
        public List<String> worldKeys() {
            return List.of(WORLD);
        }

        @Override
        public List<ChunkRef> loadedChunks(String worldKey) {
            return List.copyOf(loaded);
        }

        @Override
        public CompletionStage<Void> hold(String worldKey, List<ChunkRef> chunks) {
            return holdResult;
        }

        @Override
        public void release(String worldKey, List<ChunkRef> chunks) {
            released.addAll(chunks);
        }
    }

    private static final class FakeWorld implements DetachedWorld {
        private final FakeServer server;
        private final AtomicLong clock = new AtomicLong();
        private final List<ChunkRef> chunks = new ArrayList<>();
        private final List<ChunkRef> unloaded = new ArrayList<>();
        private int opened;
        private boolean failOpening;

        private FakeWorld(FakeServer server) {
            this.server = server;
        }

        @Override
        public CheckpointCoverage coverage() {
            return CheckpointCoverage.of();
        }

        @Override
        public List<PacketBlueprint> globalPackets(RecordingScope scope, ScoreboardSource scoreboard) {
            return List.of();
        }

        @Override
        public List<PacketBlueprint> worldPackets(RecordingScope scope, String world, List<ChunkRef> chunks) {
            if (failOpening) {
                throw new IllegalStateException("opening failed");
            }
            opened++;
            return List.of();
        }

        @Override
        public Map<TrackSubject, CheckpointSnapshot.Subject> subjectPackets(
                RecordingScope scope, Set<TrackSubject> subjects) {
            Map<TrackSubject, CheckpointSnapshot.Subject> result = new java.util.LinkedHashMap<>();
            for (TrackSubject subject : subjects) {
                result.put(subject, new CheckpointSnapshot.Subject(
                        new dev.voldechse.replayframework.adapter.CaptureSubject(subject, ""),
                        List.of("state")));
            }
            return result;
        }

        @Override
        public ChunkState chunk(ChunkRef chunk) {
            clock.addAndGet(1_000_000L);
            if (unloaded.contains(chunk)) {
                return null;
            }
            chunks.add(chunk);
            return new ChunkState(
                    List.of(new PacketBlueprint(
                            "play.clientbound.level_chunk_with_light", dev.voldechse.replayframework.adapter.paper
                                    .packet.clientbound.PacketCheckpointFamily.CHUNK_LIGHT,
                            chunk.worldKey(), "chunk:" + chunk.x() + "," + chunk.z(), new Object())),
                    List.of());
        }
    }
}
