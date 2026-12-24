package dev.voldechse.replayframework.adapter.paper.checkpoint.snapshot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.capture.CapturePoint;
import dev.voldechse.replayframework.adapter.capture.CaptureSubject;
import dev.voldechse.replayframework.adapter.capture.Coverage;
import dev.voldechse.replayframework.adapter.capture.TrackTarget;
import dev.voldechse.replayframework.adapter.checkpoint.BarrierCheckpointRequest;
import dev.voldechse.replayframework.adapter.checkpoint.CheckpointTask;
import dev.voldechse.replayframework.adapter.paper.checkpoint.CheckpointCoverage;
import dev.voldechse.replayframework.adapter.paper.checkpoint.CheckpointSnapshot.ChunkPackets;
import dev.voldechse.replayframework.adapter.paper.checkpoint.CheckpointSnapshot.StatePackets;
import dev.voldechse.replayframework.adapter.paper.checkpoint.CheckpointSnapshot;
import dev.voldechse.replayframework.adapter.paper.checkpoint.ChunkRef;
import dev.voldechse.replayframework.adapter.paper.checkpoint.PacketBlueprint;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.checkpoint.PacketCheckpointFamily;
import dev.voldechse.replayframework.api.recording.ChunkLoadingPolicy;
import dev.voldechse.replayframework.api.recording.ScoreboardSource;
import dev.voldechse.replayframework.format.track.TrackKey;
import dev.voldechse.replayframework.format.track.subject.TrackSubject;
import dev.voldechse.replayframework.format.track.type.ContainerTrack;
import dev.voldechse.replayframework.format.track.type.GlobalTrack;
import dev.voldechse.replayframework.format.track.type.SubjectTrack;
import dev.voldechse.replayframework.format.track.type.WorldTrack;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;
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
        assertEquals(10, chunks(done).size());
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
    void takesTheLoadedChunksOfTheCoverageOnly() {
        server.loaded(6); // chunks (0,0) (1,0) (0,1) (1,1) (0,2) (1,2)
        Coverage coverage = new Coverage(List.of(new Coverage.Area(WORLD, 0, 0, 15, 31)));
        CheckpointSnapshotter snapshotter = snapshotter(100);

        CompletableFuture<CheckpointSnapshot> snapshot =
                snapshotter.snapshot(request(coverage, List.of(new CheckpointTask.Terrain(), new CheckpointTask.Worlds())))
                        .toCompletableFuture();
        server.tick();

        assertEquals(List.of(new ChunkRef(WORLD, 0, 0), new ChunkRef(WORLD, 0, 1)), world.chunks);
        assertEquals(world.chunks, chunks(snapshot.join()));
    }

    @Test
    void leavesOutAChunkThatUnloadedMeanwhile() {
        server.loaded(4);
        world.unloaded.add(new ChunkRef(WORLD, 1, 0));

        CheckpointSnapshot snapshot = run(snapshotter(100));

        assertEquals(3, chunks(snapshot).size());
    }

    @Test
    void waitsForTheChunksOfAPreloadingScopeAndLetsGoOfThem() {
        CheckpointSnapshotter snapshotter = snapshotter(100);
        Coverage coverage = new Coverage(List.of(new Coverage.Area(WORLD, 0, 0, 31, 15)));
        CompletableFuture<Void> loaded = new CompletableFuture<>();
        server.holdResult = loaded;

        CompletableFuture<CheckpointSnapshot> snapshot =
                snapshotter.snapshot(new BarrierCheckpointRequest(
                        coverage, ChunkLoadingPolicy.PRELOAD_SCOPE, List.of(new CheckpointTask.Terrain(), new CheckpointTask.Worlds())))
                        .toCompletableFuture();
        server.tick();
        server.tick();

        assertFalse(snapshot.isDone(), "the chunks are still loading");
        assertEquals(0, world.opened);
        assertEquals(List.of(), server.released);

        loaded.complete(null);
        server.tick();

        assertEquals(2, chunks(snapshot.join()).size());
        assertEquals(List.of(new ChunkRef(WORLD, 0, 0), new ChunkRef(WORLD, 1, 0)), server.released);
    }

    @Test
    void failsTheSnapshotAndLetsGoOfItsChunksWhenTheWorldFails() {
        CheckpointSnapshotter snapshotter = snapshotter(100);
        Coverage coverage = new Coverage(List.of(new Coverage.Area(WORLD, 0, 0, 15, 15)));
        world.failOpening = true;

        CompletableFuture<CheckpointSnapshot> snapshot =
                snapshotter.snapshot(new BarrierCheckpointRequest(
                        coverage, ChunkLoadingPolicy.PRELOAD_SCOPE, List.of(new CheckpointTask.Terrain(), new CheckpointTask.Worlds())))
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
    void eachTrackTypeReadsItsOwnShare() {
        server.loaded(2);
        TrackSubject subject = TrackSubject.player(UUID.randomUUID());
        CheckpointSnapshot done = run(snapshotter(100), request(EVERYTHING, List.of(
                        new CheckpointTask.Global(ScoreboardSource.mainBoard()),
                        new CheckpointTask.Worlds(),
                        new CheckpointTask.Subjects(() -> Set.of(subject)),
                        new CheckpointTask.Containers())));

        assertEquals(List.of(
                        GlobalTrack.KEY, WorldTrack.key(WORLD), SubjectTrack.key(subject), ContainerTrack.key(WORLD)),
                done.contributions().stream().map(contribution -> contribution.target().key()).toList());
        assertEquals(new StatePackets(List.of("state")), done.contributions().get(2).packets());
    }

    @Test
    void aSubjectThatEntersBeforeTheCheckpointOpensIsInIt() {
        Set<TrackSubject> kept = new HashSet<>();
        TrackSubject early = TrackSubject.player(new UUID(0L, 1L));
        TrackSubject late = TrackSubject.entity(new UUID(0L, 2L));
        kept.add(early);
        CompletableFuture<CheckpointSnapshot> snapshot = snapshotter(100).snapshot(request(EVERYTHING, List.of(new CheckpointTask.Subjects(() -> Set.copyOf(kept)))))
                .toCompletableFuture();
        kept.add(late);
        server.tick();

        assertEquals(Set.of(SubjectTrack.key(early), SubjectTrack.key(late)), subjects(snapshot.join()));
    }

    @Test
    void aSubjectThatAppearsWhileTheScopeIsLoadedIsInTheFirstCheckpoint() {
        Set<TrackSubject> kept = new HashSet<>();
        TrackSubject inTheLoadedChunk = TrackSubject.entity(new UUID(0L, 3L));
        server.holdResult = new CompletableFuture<>();
        Coverage coverage = new Coverage(List.of(new Coverage.Area(WORLD, 0, 0, 15, 15)));
        CompletableFuture<CheckpointSnapshot> snapshot = snapshotter(100).snapshot(new BarrierCheckpointRequest(
                coverage, ChunkLoadingPolicy.PRELOAD_SCOPE, List.of(new CheckpointTask.Worlds(), new CheckpointTask.Subjects(() -> Set.copyOf(kept)))))
                .toCompletableFuture();
        server.tick();
        kept.add(inTheLoadedChunk);
        server.holdResult.complete(null);
        server.tick();

        assertEquals(Set.of(SubjectTrack.key(inTheLoadedChunk)), subjects(snapshot.join()));
    }

    @Test
    void theSubjectsAreAskedForOnceHoweverManyThereAre() {
        AtomicInteger asked = new AtomicInteger();
        Set<TrackSubject> many = new HashSet<>();
        for (int index = 0; index < 500; index++) {
            many.add(TrackSubject.entity(new UUID(1L, index)));
        }
        run(snapshotter(100), request(EVERYTHING, List.of(new CheckpointTask.Subjects(() -> {
                    asked.incrementAndGet();
                    return many;
                }))));

        assertEquals(1, asked.get());
    }

    @Test
    void aRecordingThatSeesNothingHasNoWorldInItsCheckpoint() {
        server.loaded(4);

        CheckpointSnapshot done = run(snapshotter(100), request(Coverage.NOTHING, List.of(
                new CheckpointTask.Global(ScoreboardSource.mainBoard()), new CheckpointTask.Worlds(),
                new CheckpointTask.Containers())));

        assertEquals(List.of(GlobalTrack.KEY),
                done.contributions().stream().map(contribution -> contribution.target().key()).toList());
        assertEquals(List.of(), world.chunks);
    }

    /** Covers every chunk the fake server has loaded. */
    private static final Coverage EVERYTHING = new Coverage(List.of(new Coverage.Area(WORLD, -1000, -1000, 1000, 1000)));

    private static BarrierCheckpointRequest request(Coverage coverage, List<CheckpointTask> tasks) {
        return new BarrierCheckpointRequest(coverage, ChunkLoadingPolicy.LOADED_ONLY, tasks);
    }

    private static Set<TrackKey> subjects(CheckpointSnapshot snapshot) {
        return snapshot.contributions().stream()
                .filter(contribution -> contribution.target() instanceof TrackTarget.Subject)
                .map(contribution -> contribution.target().key())
                .collect(Collectors.toSet());
    }

    /** The chunks of the one terrain in a checkpoint. */
    private static List<ChunkRef> chunks(CheckpointSnapshot snapshot) {
        return snapshot.contributions().stream()
                .filter(contribution -> contribution.target().equals(new TrackTarget.Terrain(WORLD)))
                .flatMap(contribution -> ((ChunkPackets) contribution.packets()).chunks().stream())
                .map(ChunkPackets.Chunk::chunk)
                .toList();
    }

    private CheckpointSnapshot run(CheckpointSnapshotter snapshotter) {
        return run(snapshotter, worldRequest());
    }

    private CheckpointSnapshot run(CheckpointSnapshotter snapshotter, BarrierCheckpointRequest request) {
        CompletableFuture<CheckpointSnapshot> snapshot = snapshotter.snapshot(request).toCompletableFuture();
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
        return request(EVERYTHING, List.of(new CheckpointTask.Terrain(), new CheckpointTask.Worlds()));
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
        public List<PacketBlueprint> globalPackets(Coverage coverage, ScoreboardSource scoreboard) {
            return List.of();
        }

        @Override
        public List<PacketBlueprint> worldPackets(Coverage coverage, String world, List<ChunkRef> chunks) {
            if (failOpening) {
                throw new IllegalStateException("opening failed");
            }
            opened++;
            return List.of();
        }

        @Override
        public List<CheckpointSnapshot.Subject> subjectPackets(Set<TrackSubject> subjects) {
            return subjects.stream()
                    .map(subject -> new CheckpointSnapshot.Subject(
                            new CaptureSubject(subject, "", Optional.of("minecraft:donkey")), List.of("state")))
                    .toList();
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
                            "play.clientbound.level_chunk_with_light", PacketCheckpointFamily.CHUNK_LIGHT,
                            chunk.worldKey(), "chunk:" + chunk.x() + "," + chunk.z(), new Object())),
                    List.of());
        }
    }
}
