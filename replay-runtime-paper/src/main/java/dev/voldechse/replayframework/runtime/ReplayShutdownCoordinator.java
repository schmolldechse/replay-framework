package dev.voldechse.replayframework.runtime;

import dev.voldechse.replayframework.core.diagnostics.ReplayDiagnosticsSnapshot;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

/**
 * The shutdown of one Paper runtime graph, once and one step after the other:
 * end the recordings and the playbacks, fail the recordings that did not
 * finish in time, give the leases back and close what the runtime shares.
 */
public final class ReplayShutdownCoordinator {
    private static final System.Logger LOGGER = System.getLogger(ReplayShutdownCoordinator.class.getName());
    /** How long recording what did not finish may take once the time is up, and closing everything. */
    private static final Duration CLEANUP = Duration.ofSeconds(5);

    private final Duration timeout;
    private final ShutdownActions actions;
    private final Supplier<ReplayDiagnosticsSnapshot> diagnostics;
    private final AtomicBoolean started = new AtomicBoolean();
    private final CompletableFuture<ShutdownResult> finished = new CompletableFuture<>();

    /**
     * @param timeout how long recordings and playbacks have to end
     * @param actions the steps
     * @param diagnostics tells what was running
     */
    public ReplayShutdownCoordinator(
            Duration timeout,
            ShutdownActions actions,
            Supplier<ReplayDiagnosticsSnapshot> diagnostics) {
        this.timeout = requirePositive(timeout, "timeout");
        this.actions = Objects.requireNonNull(actions, "actions");
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
    }

    /** Starts the shutdown once, on a thread of its own, and returns the shared completion stage. */
    public CompletionStage<ShutdownResult> shutdown() {
        if (started.compareAndSet(false, true)) {
            Thread.ofPlatform().name("replay-shutdown").start(() -> {
                try {
                    finished.complete(run());
                } catch (Throwable failure) {
                    finished.completeExceptionally(failure);
                }
            });
        }
        return finished;
    }

    /**
     * Shuts down and waits for it.
     *
     * @return empty when not even the cleanup ended in time, or it failed
     */
    public Optional<ShutdownResult> await() {
        try {
            return Optional.of(shutdown().toCompletableFuture()
                    .get(timeout.plus(CLEANUP.multipliedBy(2L)).toMillis(), TimeUnit.MILLISECONDS));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        } catch (ExecutionException | TimeoutException failure) {
            return Optional.empty();
        }
    }

    private ShutdownResult run() {
        long startedNanos = System.nanoTime();
        ReplayDiagnosticsSnapshot before = snapshot();
        boolean inTime = runWithin(timeout, actions::endRecordings, actions::endPlaybacks);
        if (!inTime) {
            runWithin(CLEANUP, actions::failOutstandingRecordings);
        }
        attempt(actions::releaseLeases);
        attempt(actions::closeSharedResources);
        return new ShutdownResult(
                inTime,
                inTime ? 0 : before.recordings().size(),
                before.playbacks().size(),
                Duration.ofNanos(System.nanoTime() - startedNanos),
                snapshot());
    }

    /** Runs steps at the same time; returns whether all of them ended in the given time. */
    private static boolean runWithin(Duration time, Step... steps) {
        long deadline = System.nanoTime() + time.toNanos();
        List<Thread> threads = Arrays.stream(steps)
                .map(step -> Thread.startVirtualThread(() -> attempt(step)))
                .toList();
        boolean ended = true;
        for (Thread thread : threads) {
            try {
                ended &= thread.join(Duration.ofNanos(Math.max(1L, deadline - System.nanoTime())));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                ended = false;
            }
        }
        threads.forEach(Thread::interrupt);
        return ended;
    }

    /** A step that fails does not keep the next ones from running; whoever owns the work reported it. */
    private static void attempt(Step step) {
        try {
            step.run();
        } catch (Exception failure) {
            LOGGER.log(System.Logger.Level.DEBUG, "a step of the shutdown failed", failure);
        }
    }

    private ReplayDiagnosticsSnapshot snapshot() {
        try {
            ReplayDiagnosticsSnapshot snapshot = diagnostics.get();
            return Objects.requireNonNull(snapshot, "diagnostics snapshot");
        } catch (RuntimeException ignored) {
            return new ReplayDiagnosticsSnapshot(
                    Instant.now(), List.of(), List.of(), 0L, 0L, 0L, 0L, 0L, Optional.empty());
        }
    }

    private static Duration requirePositive(Duration value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException(name + " must be positive");
        }
        return value;
    }

    /** The steps, each of which blocks until it is done. They keep the coordinator independent from Bukkit and Guice. */
    public interface ShutdownActions {
        void endRecordings() throws Exception;

        void failOutstandingRecordings() throws Exception;

        void endPlaybacks() throws Exception;

        void releaseLeases() throws Exception;

        void closeSharedResources() throws Exception;
    }

    /** Immutable result of one coordinated shutdown attempt. */
    public record ShutdownResult(
            boolean completedWithinTimeout,
            int forcedRecordingFailures,
            int closedPlaybackSessions,
            Duration elapsed,
            ReplayDiagnosticsSnapshot diagnostics) {
        public ShutdownResult {
            if (forcedRecordingFailures < 0 || closedPlaybackSessions < 0) {
                throw new IllegalArgumentException("shutdown counters must not be negative");
            }
            Objects.requireNonNull(elapsed, "elapsed");
            if (elapsed.isNegative()) {
                throw new IllegalArgumentException("elapsed must not be negative");
            }
            Objects.requireNonNull(diagnostics, "diagnostics");
        }
    }

    @FunctionalInterface
    private interface Step {
        void run() throws Exception;
    }
}
