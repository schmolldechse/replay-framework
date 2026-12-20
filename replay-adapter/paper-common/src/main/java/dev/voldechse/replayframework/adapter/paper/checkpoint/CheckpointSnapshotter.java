package dev.voldechse.replayframework.adapter.paper.checkpoint;

import dev.voldechse.replayframework.adapter.BarrierCheckpointRequest;
import dev.voldechse.replayframework.adapter.CheckpointEncoder.CapturePoint;
import dev.voldechse.replayframework.adapter.CheckpointTask;
import dev.voldechse.replayframework.api.recording.ChunkLoadingPolicy;
import dev.voldechse.replayframework.api.recording.CuboidRegion;
import dev.voldechse.replayframework.api.recording.RecordingScope;
import dev.voldechse.replayframework.format.track.TrackKey;
import dev.voldechse.replayframework.format.track.TrackSubject;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Takes checkpoint snapshots without holding the server thread for longer
 * than a budget per tick.
 *
 * <p>A snapshot has a window. At its opening point the {@link DetachedWorld}
 * detaches the entities and values that cannot be spread; the selected chunks
 * follow over the next ticks, as many per tick as the budget lets through.
 * The window closes at the tick that read the last chunk. The core folds the
 * frames the recording captured meanwhile into the checkpoint, so it
 * describes the state at the closing point.</p>
 *
 * <p>Requests are made from any thread; everything else runs on the server
 * thread. Chunks that unload during the window are left out, and the
 * recording's own stream tells playback that they went.</p>
 */
public final class CheckpointSnapshotter implements SnapshotSource, AutoCloseable {

    private final DetachedWorld world;
    private final SnapshotServer server;
    private final Supplier<CapturePoint> points;
    private final long budgetNanos;
    private final LongSupplier clock;
    private final Object lock = new Object();
    private final List<Job> jobs = new ArrayList<>();
    private boolean scheduled;
    private boolean closed;

    /**
     * @param world the version's reading of the world
     * @param server the server thread and its worlds
     * @param points allocates the points the window opens and closes at
     * @param tickBudget how long the checkpoints of all recordings together may use of one tick
     */
    public CheckpointSnapshotter(
            DetachedWorld world,
            SnapshotServer server,
            Supplier<CapturePoint> points,
            Duration tickBudget) {
        this(world, server, points, tickBudget, System::nanoTime);
    }

    CheckpointSnapshotter(
            DetachedWorld world,
            SnapshotServer server,
            Supplier<CapturePoint> points,
            Duration tickBudget,
            LongSupplier clock) {
        this.clock = Objects.requireNonNull(clock, "clock");
        this.world = Objects.requireNonNull(world, "world");
        this.server = Objects.requireNonNull(server, "server");
        this.points = Objects.requireNonNull(points, "points");
        Objects.requireNonNull(tickBudget, "tickBudget");
        if (tickBudget.isZero() || tickBudget.isNegative()) {
            throw new IllegalArgumentException("tickBudget must be positive");
        }
        this.budgetNanos = tickBudget.toNanos();
    }

    @Override
    public CheckpointCoverage coverage() {
        return world.coverage();
    }

    @Override
    public CompletionStage<CheckpointSnapshot> snapshot(BarrierCheckpointRequest request) {
        Objects.requireNonNull(request, "request");
        Job job = new Job(request);
        synchronized (lock) {
            if (closed) {
                return CompletableFuture.failedFuture(
                        new IllegalStateException("checkpoint snapshotter is closed"));
            }
            jobs.add(job);
            scheduleLocked();
        }
        return job.result;
    }

    /** Fails the snapshots that are still being taken and refuses new ones. */
    @Override
    public void close() {
        List<Job> pending;
        synchronized (lock) {
            closed = true;
            pending = List.copyOf(jobs);
            jobs.clear();
        }
        IllegalStateException closing = new IllegalStateException("checkpoint snapshotter is closed");
        for (Job job : pending) {
            job.fail(closing);
        }
    }

    private void scheduleLocked() {
        if (!scheduled) {
            scheduled = true;
            server.nextTick(this::tick);
        }
    }

    /** One server tick of work, FIFO over the requests, until the budget is used. */
    private void tick() {
        List<Job> due;
        synchronized (lock) {
            scheduled = false;
            due = List.copyOf(jobs);
        }
        long deadline = clock.getAsLong() + budgetNanos;
        boolean first = true;
        for (Job job : due) {
            if (!first && clock.getAsLong() >= deadline) {
                break;
            }
            try {
                job.advance(deadline);
            } catch (Throwable failure) {
                job.fail(failure);
            }
            first = false;
        }
        synchronized (lock) {
            jobs.removeIf(job -> job.finished);
            if (!jobs.isEmpty() && !closed) {
                scheduleLocked();
            }
        }
    }

    private final class Job {
        private final BarrierCheckpointRequest request;
        private final CompletableFuture<CheckpointSnapshot> result = new CompletableFuture<>();
        private final Map<String, List<ChunkRef>> held = new TreeMap<>();
        /** Scene packets by track: mutable while chunks are appended. */
        private final Map<TrackKey, List<PacketBlueprint>> scene = new LinkedHashMap<>();
        /** Subject state packets by track. */
        private final Map<TrackKey, CheckpointSnapshot.Subjects> subjects = new LinkedHashMap<>();
        /** Block state packets by track: mutable while chunks are appended. */
        private final Map<TrackKey, List<Object>> blocks = new LinkedHashMap<>();
        /** Block task world by track. */
        private final Map<TrackKey, String> blockWorlds = new HashMap<>();
        /** World tasks by world key. */
        private final Map<String, List<TrackKey>> worldTracks = new LinkedHashMap<>();
        /** Block tasks by world key. */
        private final Map<String, List<TrackKey>> blockTracks = new LinkedHashMap<>();
        private volatile boolean preloaded;
        private volatile Throwable preloadFailure;
        private volatile boolean finished;
        private Step step = Step.PLAN;
        private List<ChunkRef> chunks = List.of();
        private int next;
        private CapturePoint opening;

        private Job(BarrierCheckpointRequest request) {
            this.request = request;
        }

        private void advance(long deadline) {
            if (step == Step.PLAN) {
                plan();
            }
            if (step == Step.PRELOAD) {
                if (preloadFailure != null) {
                    throw new IllegalStateException("chunks could not be loaded", preloadFailure);
                }
                if (!preloaded) {
                    return;
                }
                step = Step.OPEN;
            }
            if (step == Step.OPEN) {
                open();
                step = Step.CHUNKS;
            }
            if (step == Step.CHUNKS) {
                while (next < chunks.size()) {
                    DetachedWorld.ChunkState state = world.chunk(chunks.get(next));
                    if (state != null) {
                        String worldKey = chunks.get(next).worldKey();
                        for (TrackKey track : worldTracks.getOrDefault(worldKey, List.of())) {
                            scene.computeIfAbsent(track, ignored -> new ArrayList<>()).addAll(state.packets());
                        }
                        for (TrackKey track : blockTracks.getOrDefault(worldKey, List.of())) {
                            blocks.computeIfAbsent(track, ignored -> new ArrayList<>()).addAll(state.blockStates());
                        }
                    }
                    next++;
                    if (next < chunks.size() && clock.getAsLong() >= deadline) {
                        return;
                    }
                }
                step = Step.CLOSE;
            }
            CapturePoint closing = Objects.requireNonNull(points.get(), "points returned null");
            releaseHeld();
            finished = true;
            result.complete(buildSnapshot(closing));
        }

        private void open() {
            opening = Objects.requireNonNull(points.get(), "points returned null");
            RecordingScope scope = scope(request);
            Set<TrackSubject> kept = null;
            for (CheckpointTask task : request.tasks()) {
                switch (task) {
                    case CheckpointTask.Global global -> scene.put(
                            global.key(),
                            new ArrayList<>(world.globalPackets(scope, global.scoreboard())));
                    case CheckpointTask.World worldTask -> {
                        List<ChunkRef> worldChunks = chunks.stream()
                                .filter(chunk -> chunk.worldKey().equals(worldTask.world()))
                                .toList();
                        scene.put(worldTask.key(), new ArrayList<>(
                                world.worldPackets(scope, worldTask.world(), worldChunks)));
                        worldTracks.computeIfAbsent(worldTask.world(), ignored -> new ArrayList<>())
                                .add(worldTask.key());
                    }
                    case CheckpointTask.BlockState block -> {
                        blocks.put(block.key(), new ArrayList<>());
                        blockWorlds.put(block.key(), block.world());
                        blockTracks.computeIfAbsent(block.world(), ignored -> new ArrayList<>())
                                .add(block.key());
                    }
                    case CheckpointTask.Subject subject -> {
                        if (kept == null) {
                            kept = new LinkedHashSet<>();
                            for (CheckpointTask other : request.tasks()) {
                                if (other instanceof CheckpointTask.Subject candidate) {
                                    kept.addAll(candidate.kept().get());
                                }
                            }
                            Map<TrackSubject, CheckpointSnapshot.Subject> captured =
                                    world.subjectPackets(scope, kept);
                            for (CheckpointTask other : request.tasks()) {
                                if (other instanceof CheckpointTask.Subject subjectTask) {
                                    CheckpointSnapshot.Subject found = captured.get(subjectTask.subject());
                                    if (found != null) {
                                        subjects.put(subjectTask.key(), new CheckpointSnapshot.Subjects(
                                                found.subject(), found.packets()));
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (kept == null) {
                for (CheckpointTask task : request.tasks()) {
                    if (task instanceof CheckpointTask.Subject) {
                        throw new IllegalStateException("subject tasks must be opened together");
                    }
                }
            }
        }

        private CheckpointSnapshot buildSnapshot(CapturePoint closing) {
            Map<TrackKey, CheckpointSnapshot.TaskResult> results = new LinkedHashMap<>();
            for (CheckpointTask task : request.tasks()) {
                switch (task) {
                    case CheckpointTask.Global ignored -> results.put(task.key(),
                            new CheckpointSnapshot.Scene(scene.getOrDefault(task.key(), List.of())));
                    case CheckpointTask.World ignored -> results.put(task.key(),
                            new CheckpointSnapshot.Scene(scene.getOrDefault(task.key(), List.of())));
                    case CheckpointTask.Subject ignored -> {
                        CheckpointSnapshot.Subjects found = subjects.get(task.key());
                        if (found != null) {
                            results.put(task.key(), found);
                        }
                    }
                    case CheckpointTask.BlockState ignored -> results.put(task.key(),
                            new CheckpointSnapshot.Blocks(
                                    blockWorlds.get(task.key()),
                                    blocks.getOrDefault(task.key(), List.of())));
                }
            }
            return new CheckpointSnapshot(opening, closing, results);
        }

        private void plan() {
            RecordingScope scope = scope(request);
            Map<String, List<ChunkBounds>> regions = regionsByWorld(scope);
            Set<String> requested = new LinkedHashSet<>();
            scope.worlds().forEach(key -> requested.add(key.toString()));
            Set<String> neededWorlds = new LinkedHashSet<>();
            for (CheckpointTask task : request.tasks()) {
                if (task instanceof CheckpointTask.World worldTask) {
                    neededWorlds.add(worldTask.world());
                } else if (task instanceof CheckpointTask.BlockState blockTask) {
                    neededWorlds.add(blockTask.world());
                }
            }
            List<String> selected = server.worldKeys().stream()
                    .map(world -> StableText.require(world, "worldKey"))
                    .distinct()
                    .sorted()
                    .filter(world -> requested.isEmpty() || requested.contains(world))
                    .filter(world -> regions.isEmpty() || regions.containsKey(world))
                    .filter(neededWorlds::contains)
                    .toList();
            List<ChunkRef> chosen = new ArrayList<>();
            if (scope.chunkLoadingPolicy() == ChunkLoadingPolicy.LOADED_ONLY) {
                for (String world : selected) {
                    for (ChunkRef chunk : server.loadedChunks(world)) {
                        if (isInsideAnyRegion(world, chunk, regions)) {
                            chosen.add(chunk);
                        }
                    }
                }
                chunks = distinctSorted(chosen);
                step = Step.OPEN;
                return;
            }
            if (scope.regions().isEmpty()) {
                if (scope.chunkLoadingPolicy() == ChunkLoadingPolicy.PRELOAD_SCOPE) {
                    throw new IllegalArgumentException("PRELOAD_SCOPE requires bounded regions");
                }
                chunks = List.of();
                step = Step.OPEN;
                return;
            }
            for (String world : selected) {
                for (ChunkBounds bounds : regions.getOrDefault(world, List.of())) {
                    for (int x = bounds.minX; x <= bounds.maxX; x++) {
                        for (int z = bounds.minZ; z <= bounds.maxZ; z++) {
                            chosen.add(new ChunkRef(world, x, z));
                        }
                    }
                }
            }
            chunks = distinctSorted(chosen);
            List<CompletableFuture<Void>> loads = new ArrayList<>();
            for (ChunkRef chunk : chunks) {
                held.computeIfAbsent(chunk.worldKey(), ignored -> new ArrayList<>()).add(chunk);
            }
            for (Map.Entry<String, List<ChunkRef>> entry : held.entrySet()) {
                loads.add(server.hold(entry.getKey(), entry.getValue()).toCompletableFuture());
            }
            step = Step.PRELOAD;
            CompletableFuture.allOf(loads.toArray(CompletableFuture[]::new)).whenComplete((ignored, failure) -> {
                preloadFailure = failure;
                preloaded = true;
            });
        }

        private void fail(Throwable failure) {
            finished = true;
            releaseHeld();
            result.completeExceptionally(failure);
        }

        private void releaseHeld() {
            for (Map.Entry<String, List<ChunkRef>> entry : held.entrySet()) {
                try {
                    server.release(entry.getKey(), entry.getValue());
                } catch (RuntimeException ignored) {
                    // The window is over; a chunk that cannot be let go of unloads with its world.
                }
            }
            held.clear();
        }
    }

    private static RecordingScope scope(BarrierCheckpointRequest request) {
        if (request.tasks().isEmpty()) {
            return RecordingScope.builder().build();
        }
        return switch (request.tasks().getFirst()) {
            case CheckpointTask.Global global -> global.scope();
            case CheckpointTask.World world -> world.scope();
            case CheckpointTask.Subject subject -> subject.scope();
            case CheckpointTask.BlockState block -> block.scope();
        };
    }

    private enum Step {
        PLAN,
        PRELOAD,
        OPEN,
        CHUNKS,
        CLOSE
    }

    private static List<ChunkRef> distinctSorted(List<ChunkRef> chunks) {
        return new ArrayList<>(new LinkedHashSet<>(chunks.stream().sorted(ChunkRef.ORDER).toList()));
    }

    private static Map<String, List<ChunkBounds>> regionsByWorld(RecordingScope scope) {
        Map<String, List<ChunkBounds>> regions = new HashMap<>();
        for (CuboidRegion region : scope.regions()) {
            regions.computeIfAbsent(region.world().toString(), ignored -> new ArrayList<>())
                    .add(ChunkBounds.from(region));
        }
        return regions;
    }

    private static boolean isInsideAnyRegion(String world, ChunkRef chunk, Map<String, List<ChunkBounds>> regions) {
        List<ChunkBounds> bounds = regions.get(world);
        if (bounds == null) {
            return regions.isEmpty();
        }
        return bounds.stream().anyMatch(bound -> bound.contains(chunk));
    }

    private record ChunkBounds(int minX, int maxX, int minZ, int maxZ) {
        private static ChunkBounds from(CuboidRegion region) {
            return new ChunkBounds(
                    Math.floorDiv(region.min().x(), 16),
                    Math.floorDiv(region.max().x(), 16),
                    Math.floorDiv(region.min().z(), 16),
                    Math.floorDiv(region.max().z(), 16));
        }

        private boolean contains(ChunkRef chunk) {
            return chunk.x() >= minX && chunk.x() <= maxX && chunk.z() >= minZ && chunk.z() <= maxZ;
        }
    }
}
