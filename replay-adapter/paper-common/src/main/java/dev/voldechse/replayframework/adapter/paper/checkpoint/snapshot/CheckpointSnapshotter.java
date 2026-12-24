package dev.voldechse.replayframework.adapter.paper.checkpoint.snapshot;

import dev.voldechse.replayframework.adapter.capture.CapturePoint;
import dev.voldechse.replayframework.adapter.capture.Coverage;
import dev.voldechse.replayframework.adapter.checkpoint.BarrierCheckpointRequest;
import dev.voldechse.replayframework.adapter.paper.checkpoint.CheckpointCoverage;
import dev.voldechse.replayframework.adapter.paper.checkpoint.CheckpointSnapshot;
import dev.voldechse.replayframework.adapter.paper.checkpoint.ChunkRef;
import dev.voldechse.replayframework.adapter.paper.checkpoint.SnapshotSource;
import dev.voldechse.replayframework.api.recording.ChunkLoadingPolicy;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Takes checkpoint snapshots without holding the server thread for longer
 * than a budget per tick.
 *
 * <p>A snapshot has a window. At its opening point each {@link CheckpointPart}
 * detaches what cannot be spread. The selected chunks
 * follow over the next ticks, as many per tick as the budget lets through.
 * The window closes at the tick that read the last chunk. The core folds the
 * frames the recording captured meanwhile into the checkpoint, so it
 * describes the state at the closing point.</p>
 *
 * <p>Requests are made from any thread. Everything else runs on the server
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
        private final List<CheckpointPart> parts;
        private volatile boolean preloaded;
        private volatile Throwable preloadFailure;
        private volatile boolean finished;
        private Step step = Step.PLAN;
        private List<ChunkRef> chunks = List.of();
        private int next;
        private CapturePoint opening;

        private Job(BarrierCheckpointRequest request) {
            this.request = request;
            this.parts = request.tasks().stream().map(CheckpointPart::of).toList();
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
                        for (CheckpointPart part : parts) {
                            part.chunk(chunks.get(next), state);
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
            Map<String, List<ChunkRef>> byWorld = new TreeMap<>();
            chunks.forEach(chunk -> byWorld.computeIfAbsent(chunk.worldKey(), _ -> new ArrayList<>()).add(chunk));
            parts.forEach(part -> part.open(world, request.coverage(), byWorld));
        }

        private CheckpointSnapshot buildSnapshot(CapturePoint closing) {
            return new CheckpointSnapshot(opening, closing, parts.stream()
                    .flatMap(part -> part.contributions().stream())
                    .toList());
        }

        private void plan() {
            if (parts.stream().noneMatch(CheckpointPart::readsChunks)) {
                step = Step.OPEN;
                return;
            }
            Coverage coverage = request.coverage();
            Set<String> worlds = new TreeSet<>(coverage.worlds());
            worlds.retainAll(server.worldKeys());
            List<ChunkRef> chosen = new ArrayList<>();
            if (request.chunkLoading() == ChunkLoadingPolicy.LOADED_ONLY) {
                for (String world : worlds) {
                    List<Coverage.Area> areas = coverage.areas(world);
                    for (ChunkRef chunk : server.loadedChunks(world)) {
                        if (areas.stream().anyMatch(area -> area.touchesChunk(chunk.x(), chunk.z()))) {
                            chosen.add(chunk);
                        }
                    }
                }
                chunks = distinctSorted(chosen);
                step = Step.OPEN;
                return;
            }
            for (String world : worlds) {
                for (Coverage.Area area : coverage.areas(world)) {
                    for (int x = area.minX() >> 4; x <= area.maxX() >> 4; x++) {
                        for (int z = area.minZ() >> 4; z <= area.maxZ() >> 4; z++) {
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
                    // The window is over. A chunk ticket that cannot be released ends when its
                    // world unloads.
                }
            }
            held.clear();
        }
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
}
