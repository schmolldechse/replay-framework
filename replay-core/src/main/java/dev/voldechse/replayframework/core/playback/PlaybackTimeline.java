package dev.voldechse.replayframework.core.playback;

import dev.voldechse.replayframework.adapter.PlaybackBridge;
import dev.voldechse.replayframework.api.playback.PlaybackBufferOptions;
import dev.voldechse.replayframework.api.playback.PlaybackEndReason;
import dev.voldechse.replayframework.api.playback.PlaybackSnapshot;
import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.api.playback.PlaybackStatus;
import dev.voldechse.replayframework.core.playback.buffer.PlaybackBuffer;
import dev.voldechse.replayframework.core.playback.buffer.PrefetchPlanner;
import dev.voldechse.replayframework.core.playback.metrics.PlaybackObserver;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import dev.voldechse.replayframework.format.index.ReplayIndex;
import dev.voldechse.replayframework.format.index.SeekPoint;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/** Owns the state and serialized commands of one viewer timeline. */
final class PlaybackTimeline implements AutoCloseable {

    @FunctionalInterface
    interface CheckpointLoader {
        CompletionStage<List<RawPacketFrame>> load(SeekPoint point);
    }

    interface PlaybackData {
        CompletionStage<BufferProgress> ensureAvailable(
                Duration position,
                PlaybackSpeed speed,
                PrefetchPlanner.Direction direction);

        CompletionStage<List<RawPacketFrame>> checkpointFrames(BarrierTimeline.Barrier barrier);

        CompletionStage<List<RawPacketFrame>> framesBetween(
                Duration startInclusive,
                Duration endInclusive);

        default CompletionStage<List<RawPacketFrame>> framesAfter(
                BarrierTimeline.Barrier barrier,
                Duration endExclusive) {
            return framesBetween(
                    Duration.ofNanos(barrier.elapsedNanos()), endExclusive);
        }

        BufferProgress progress(Duration position);

        void close();
    }

    /** Internal observer for state transitions produced by the timeline. */
    interface Listener {
        default void onStatusChanged(
                PlaybackStatus previous,
                PlaybackStatus current,
                PlaybackSnapshot snapshot) {
        }

        default void onSpeedChanged(
                PlaybackSpeed previous,
                PlaybackSpeed current,
                PlaybackSnapshot snapshot) {
        }

        default void onSeeked(Duration requestedPosition, PlaybackSnapshot snapshot) {
        }

        default void onBufferChanged(PlaybackSnapshot snapshot) {
        }

        /**
         * The session ended: it was closed or it failed. Called once.
         * Reaching the end of the recording is a status change, not a
         * completion.
         */
        default void onCompleted(PlaybackSnapshot snapshot, PlaybackEndReason reason, Throwable failure) {
        }

        static Listener noOp() {
            return new Listener() {
            };
        }
    }

    record BufferProgress(
            Duration bufferedBehind,
            Duration bufferedAhead,
            boolean minimumResumeSatisfied) {
        BufferProgress {
            Objects.requireNonNull(bufferedBehind, "bufferedBehind");
            Objects.requireNonNull(bufferedAhead, "bufferedAhead");
            if (bufferedBehind.isNegative() || bufferedAhead.isNegative()) {
                throw new IllegalArgumentException("buffer durations must not be negative");
            }
        }
    }

    private final long durationNanos;
    private final PlaybackData data;
    private final PlaybackBridge bridge;
    private final Executor commandExecutor;
    private final LongSupplier nowNanos;
    private final Listener listener;
    private final PlaybackObserver observer;
    private final Object stateLock = new Object();
    private final PlaybackClock clock;
    private final SeekEngine seekEngine;
    private final PacketScheduler scheduler;
    private PlaybackStatus status = PlaybackStatus.PREPARING;
    private boolean desiredPlaying;
    private boolean prepared;
    private boolean closed;
    private boolean completionNotified;
    private boolean resourcesClosed;
    private boolean sceneValid;
    private boolean operationActive;
    /** Completes when the viewer's world is decided; later operations wait for it. */
    private volatile CompletionStage<Void> worldChange = CompletableFuture.completedFuture(null);
    private long operationGeneration;
    private BufferProgress lastProgress = new BufferProgress(Duration.ZERO, Duration.ZERO, false);

    PlaybackTimeline(
            Duration duration,
            ReplayIndex index,
            PlaybackData data,
            PlaybackBridge bridge,
            PlaybackBufferOptions options,
            Executor commandExecutor,
            LongSupplier nowNanos) {
        this(
                duration,
                BarrierTimeline.from(index),
                data,
                bridge,
                options,
                commandExecutor,
                nowNanos,
                Listener.noOp());
    }

    PlaybackTimeline(
            Duration duration,
            ReplayIndex index,
            PlaybackData data,
            PlaybackBridge bridge,
            PlaybackBufferOptions options,
            Executor commandExecutor,
            LongSupplier nowNanos,
            Listener listener) {
        this(duration, BarrierTimeline.from(index), data, bridge, options, commandExecutor, nowNanos,
                listener, PlaybackObserver.NONE);
    }

    PlaybackTimeline(
            Duration duration,
            ReplayIndex index,
            PlaybackData data,
            PlaybackBridge bridge,
            PlaybackBufferOptions options,
            Executor commandExecutor,
            LongSupplier nowNanos,
            Listener listener,
            PlaybackObserver observer) {
        this(duration, BarrierTimeline.from(index), data, bridge, options, commandExecutor, nowNanos,
                listener, observer);
    }

    PlaybackTimeline(
            Duration duration,
            BarrierTimeline barriers,
            PlaybackData data,
            PlaybackBridge bridge,
            PlaybackBufferOptions options,
            Executor commandExecutor,
            LongSupplier nowNanos) {
        this(
                duration,
                barriers,
                data,
                bridge,
                options,
                commandExecutor,
                nowNanos,
                Listener.noOp());
    }

    PlaybackTimeline(
            Duration duration,
            BarrierTimeline barriers,
            PlaybackData data,
            PlaybackBridge bridge,
            PlaybackBufferOptions options,
            Executor commandExecutor,
            LongSupplier nowNanos,
            Listener listener) {
        this(duration, barriers, data, bridge, options, commandExecutor, nowNanos, listener, PlaybackObserver.NONE);
    }

    PlaybackTimeline(
            Duration duration,
            BarrierTimeline barriers,
            PlaybackData data,
            PlaybackBridge bridge,
            PlaybackBufferOptions options,
            Executor commandExecutor,
            LongSupplier nowNanos,
            Listener listener,
            PlaybackObserver observer) {
        this.durationNanos = toNanos(duration, "duration");
        if (durationNanos < 0L) {
            throw new IllegalArgumentException("duration must not be negative");
        }
        this.data = Objects.requireNonNull(data, "data");
        this.bridge = Objects.requireNonNull(bridge, "bridge");
        Objects.requireNonNull(options, "options");
        this.commandExecutor = new SerialExecutor(
                Objects.requireNonNull(commandExecutor, "commandExecutor"));
        this.nowNanos = Objects.requireNonNull(nowNanos, "nowNanos");
        this.listener = Objects.requireNonNull(listener, "listener");
        this.observer = Objects.requireNonNull(observer, "observer");
        this.clock = new PlaybackClock(durationNanos, PlaybackSpeed.NORMAL, nowNanos);
        this.seekEngine = new SeekEngine(
                Objects.requireNonNull(barriers, "barriers"),
                duration,
                data,
                bridge,
                commandExecutor);
        this.scheduler = new PacketScheduler(
                clock,
                data,
                bridge,
                new SchedulerListener(),
                options,
                observer);
    }

    static MergedTrackData.TrackData adapt(
            PlaybackBuffer buffer,
            CheckpointLoader checkpointLoader) {
        Objects.requireNonNull(buffer, "buffer");
        Objects.requireNonNull(checkpointLoader, "checkpointLoader");
        return new MergedTrackData.TrackData() {
            @Override
            public CompletionStage<BufferProgress> ensureAvailable(
                    Duration position,
                    PlaybackSpeed speed,
                    PrefetchPlanner.Direction direction) {
                return buffer.ensureAvailable(position, speed, direction)
                        .thenApply(progress -> new BufferProgress(
                                progress.bufferedBehind(),
                                progress.bufferedAhead(),
                                progress.minimumResumeSatisfied()));
            }

            @Override
            public CompletionStage<List<RawPacketFrame>> checkpointFrames(SeekPoint point) {
                return checkpointLoader.load(point);
            }

            @Override
            public CompletionStage<List<RawPacketFrame>> framesBetween(
                    Duration startInclusive,
                    Duration endInclusive) {
                return buffer.framesBetween(startInclusive, endInclusive);
            }

            @Override
            public CompletionStage<List<RawPacketFrame>> framesAfter(
                    SeekPoint checkpoint,
                    Duration endExclusive) {
                return buffer.framesAfter(checkpoint, endExclusive);
            }

            @Override
            public BufferProgress progress(Duration position) {
                PlaybackBuffer.BufferProgress progress = buffer.progress(position);
                return new BufferProgress(
                        progress.bufferedBehind(),
                        progress.bufferedAhead(),
                        progress.minimumResumeSatisfied());
            }

            @Override
            public void close() {
                buffer.close();
            }
        };
    }

    void play() {
        commandExecutor.execute(() -> {
            StatusTransition transition;
            synchronized (stateLock) {
                if (isTerminal()) {
                    return;
                }
                if (status == PlaybackStatus.ENDED) {
                    return;
                }
                desiredPlaying = true;
                if (!prepared) {
                    transition = setStatusLocked(PlaybackStatus.PREPARING);
                } else if (status == PlaybackStatus.PLAYING) {
                    clock.play(nowNanos.getAsLong());
                    transition = null;
                    scheduler.start();
                    scheduler.wake();
                } else {
                    transition = setStatusLocked(PlaybackStatus.BUFFERING);
                    scheduler.start();
                    scheduler.wake();
                }
            }
            notifyStatus(transition);
        });
    }

    void pause() {
        commandExecutor.execute(() -> {
            StatusTransition transition;
            synchronized (stateLock) {
                if (isTerminal()) {
                    return;
                }
                desiredPlaying = false;
                clock.pause(nowNanos.getAsLong());
                if (status == PlaybackStatus.PLAYING
                        || status == PlaybackStatus.BUFFERING) {
                    transition = setStatusLocked(PlaybackStatus.PAUSED);
                } else {
                    transition = null;
                }
                scheduler.wake();
            }
            notifyStatus(transition);
        });
    }

    void speed(PlaybackSpeed speed) {
        Objects.requireNonNull(speed, "speed");
        commandExecutor.execute(() -> {
            SpeedTransition transition = null;
            synchronized (stateLock) {
                if (isTerminal()) {
                    return;
                }
                PlaybackSpeed previous = clock.speed();
                clock.setSpeed(speed, nowNanos.getAsLong());
                if (previous != speed) {
                    transition = new SpeedTransition(previous, speed, snapshotLocked());
                    scheduler.invalidatePrefetch();
                } else {
                    scheduler.wake();
                }
            }
            notifySpeed(transition);
        });
    }

    CompletionStage<PlaybackSnapshot> prepare() {
        return enqueueAsync(() -> {
            StatusTransition preparing;
            OperationStart operation;
            synchronized (stateLock) {
                if (closed || status == PlaybackStatus.FAILED) {
                    return failedTerminal();
                }
                if (prepared) {
                    return CompletableFuture.completedFuture(snapshotLocked());
                }
                preparing = setStatusLocked(PlaybackStatus.BUFFERING);
                operation = startOperation(false);
            }
            notifyStatus(preparing);
            long generation = operation.generation();
            if (operation.superseded()) {
                bridge.discardQueuedReplayPackets();
            }
            return seekEngine.seekTo(
                            Duration.ZERO,
                            clock.speed(),
                            false,
                            () -> isCurrentOperation(generation))
                    .thenApplyAsync(result -> {
                        StatusTransition preparedTransition;
                        BufferProgress previousProgress;
                        PlaybackSnapshot snapshot;
                        synchronized (stateLock) {
                            if (generation != operationGeneration || isTerminal()) {
                                throw new IllegalStateException(
                                        "playback preparation is no longer current");
                            }
                            previousProgress = applySeekResult(result);
                            prepared = true;
                            completeOperationLocked(generation, true);
                            if (desiredPlaying && result.positionNanos() < durationNanos) {
                                clock.play(nowNanos.getAsLong());
                                preparedTransition = setStatusLocked(PlaybackStatus.PLAYING);
                                scheduler.start();
                                scheduler.wake();
                            } else {
                                preparedTransition = setStatusLocked(PlaybackStatus.PAUSED);
                            }
                            snapshot = snapshotLocked();
                        }
                        notifyBuffer(previousProgress, snapshot);
                        notifyStatus(preparedTransition);
                        return snapshot;
                    }, commandExecutor)
                    .exceptionallyCompose(failure -> cancelled(failure)
                            ? CompletableFuture.completedFuture(snapshot())
                            : failPreparation(failure));
        });
    }

    CompletionStage<PlaybackSnapshot> restart() {
        return seek(Duration.ZERO);
    }

    /** What the viewer's scene shows, as one consistent copy. */
    dev.voldechse.replayframework.adapter.playback.ShownScene shownScene() {
        return bridge.shown();
    }

    /**
     * Switches the recorded world the viewer watches as one operation: it
     * holds back and drops everything queued for the old world, lets the
     * integration move the viewer, selects the new world and builds its scene
     * at the current position. Operations that start meanwhile wait until the
     * viewer's world is settled, so nothing of the old world is sent to a
     * viewer who has moved.
     *
     * @param world the recorded world to show
     * @param move moves the viewer; its failure leaves the old world in place
     * @param select checks the viewer's world and selects the world's scene; its
     *               failure fails the timeline, because the client may be in a
     *               world the scene cannot be shown in
     */
    CompletionStage<PlaybackSnapshot> switchWorld(
            String world,
            Supplier<CompletionStage<Void>> move,
            Runnable select) {
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(move, "move");
        Objects.requireNonNull(select, "select");
        OperationStart operation = startOperation(false);
        scheduler.suspendEmission();
        discardSupersededOperation(operation);
        WorldChange change = new WorldChange(world, move, select, new CompletableFuture<>());
        return enqueueAsync(() -> {
            worldChange = change.settled();
            long current = clock.positionNanos(nowNanos.getAsLong());
            return beginSeek(Duration.ofNanos(current), operation, change)
                    .whenComplete((ignored, failure) -> change.settled().complete(null));
        });
    }

    CompletionStage<PlaybackSnapshot> seekTo(Duration position) {
        Objects.requireNonNull(position, "position");
        return seek(position);
    }

    CompletionStage<PlaybackSnapshot> seekBy(Duration delta) {
        Objects.requireNonNull(delta, "delta");
        OperationStart operation = startOperation(true);
        scheduler.suspendEmission();
        discardSupersededOperation(operation);
        return enqueueAsync(() -> {
            long current = clock.positionNanos(nowNanos.getAsLong());
            long deltaNanos;
            try {
                deltaNanos = delta.toNanos();
            } catch (ArithmeticException exception) {
                deltaNanos = delta.isNegative() ? Long.MIN_VALUE : Long.MAX_VALUE;
            }
            long target;
            try {
                target = Math.addExact(current, deltaNanos);
            } catch (ArithmeticException exception) {
                target = deltaNanos < 0L ? Long.MIN_VALUE : Long.MAX_VALUE;
            }
            return beginSeek(Duration.ofNanos(target), operation, null);
        });
    }

    CompletionStage<PlaybackSnapshot> closeAsync() {
        return closeAsync(PlaybackEndReason.CLOSED);
    }

    /**
     * Closes the timeline in order with its other operations, frees its
     * resources and then reports the completion.
     */
    CompletionStage<PlaybackSnapshot> closeAsync(PlaybackEndReason reason) {
        Objects.requireNonNull(reason, "reason");
        return enqueueAsync(() -> {
            StatusTransition closedTransition = markClosed();
            if (closedTransition == null) {
                return CompletableFuture.completedFuture(snapshot());
            }
            notifyStatus(closedTransition);
            return stopAndCloseResources(reason, true);
        });
    }

    /**
     * Closes the timeline on the calling thread and reports the completion
     * before returning; the resources are freed afterwards in order with the
     * timeline's other operations. For a viewer that leaves the server and for
     * runtime shutdown, where the completion must reach listeners in the same
     * server tick. Operations still running see the timeline closed and stop.
     */
    CompletionStage<PlaybackSnapshot> closeNow(PlaybackEndReason reason) {
        Objects.requireNonNull(reason, "reason");
        StatusTransition closedTransition = markClosed();
        if (closedTransition == null) {
            return CompletableFuture.completedFuture(snapshot());
        }
        notifyStatus(closedTransition);
        notifyCompleted(closedTransition.snapshot(), reason, null);
        return enqueueAsync(() -> stopAndCloseResources(reason, false));
    }

    /** Marks the timeline closed; null when it already was. */
    private StatusTransition markClosed() {
        synchronized (stateLock) {
            if (closed) {
                return null;
            }
            closed = true;
            desiredPlaying = false;
            operationGeneration++;
            operationActive = false;
            sceneValid = false;
            // Only `closed` guards CLOSED, so the status still differs here.
            return Objects.requireNonNull(setStatusLocked(PlaybackStatus.CLOSED), "closed transition");
        }
    }

    private CompletionStage<PlaybackSnapshot> stopAndCloseResources(
            PlaybackEndReason reason,
            boolean notifyCompletion) {
        return scheduler.stop()
                .thenRunAsync(() -> {
                    RuntimeException failure = null;
                    try {
                        closeResources();
                    } catch (RuntimeException exception) {
                        failure = exception;
                    }
                    if (notifyCompletion) {
                        notifyCompleted(snapshot(), reason, failure);
                    }
                    if (failure != null) {
                        throw failure;
                    }
                }, commandExecutor)
                .thenApplyAsync(ignored -> snapshot(), commandExecutor);
    }

    /** Fails the timeline when the adapter reports an asynchronous send error. */
    void failFromBridge(Throwable failure) {
        Objects.requireNonNull(failure, "failure");
        enqueueAsync(() -> failOperation(failure)).exceptionally(ignored -> null);
    }

    @Override
    public void close() {
        closeAsync();
    }

    PlaybackSnapshot snapshot() {
        BufferProgress previousProgress;
        PlaybackSnapshot snapshot;
        synchronized (stateLock) {
            previousProgress = lastProgress;
            if (!closed) {
                lastProgress = data.progress(Duration.ofNanos(clock.positionNanos(
                        nowNanos.getAsLong())));
            }
            snapshot = snapshotLocked();
        }
        notifyBuffer(previousProgress, snapshot);
        return snapshot;
    }

    void runSchedulerOnce(long nowNanos) {
        scheduler.runOnce(nowNanos);
    }

    private CompletionStage<PlaybackSnapshot> seek(Duration target) {
        OperationStart operation = startOperation(true);
        scheduler.suspendEmission();
        discardSupersededOperation(operation);
        return enqueueAsync(() -> beginSeek(target, operation, null));
    }

    private CompletionStage<PlaybackSnapshot> beginSeek(
            Duration target,
            OperationStart operation,
            WorldChange change) {
        long generation = operation.generation();
        final boolean resume;
        final Duration requestedPosition = normalizeRequestedPosition(target);
        StatusTransition bufferingTransition;
        synchronized (stateLock) {
            if (!isCurrentOperationLocked(generation)) {
                return CompletableFuture.failedFuture(
                        new java.util.concurrent.CancellationException(
                                "seek was superseded before it started"));
            }
            if (isTerminal()) {
                return failedTerminal();
            }
            resume = desiredPlaying;
            clock.pause(nowNanos.getAsLong());
            bufferingTransition = setStatusLocked(PlaybackStatus.BUFFERING);
        }
        notifyStatus(bufferingTransition);
        CompletionStage<Void> outboundIdle;
        try {
            outboundIdle = Objects.requireNonNull(
                    bridge.awaitOutboundIdle(),
                    "awaitOutboundIdle result");
        } catch (RuntimeException exception) {
            outboundIdle = CompletableFuture.failedFuture(exception);
        }
        AtomicReference<Throwable> moveFailure = new AtomicReference<>();
        // A seek waits for a world change in flight; the change itself does not.
        return outboundIdle
                .thenComposeAsync(ignored -> change == null
                        ? worldChange
                        : changeWorld(change, generation, moveFailure), commandExecutor)
                .thenComposeAsync(ignored -> seekEngine.seekTo(
                                target,
                                clock.speed(),
                                resume,
                                operation.incrementalEligible(),
                                () -> isCurrentOperation(generation)),
                        commandExecutor)
                .thenApplyAsync(result -> {
                    StatusTransition finalTransition;
                    BufferProgress previousProgress;
                    PlaybackSnapshot snapshot;
                    synchronized (stateLock) {
                        if (generation != operationGeneration || isTerminal()) {
                            throw new IllegalStateException("seek is no longer current");
                        }
                        previousProgress = applySeekResult(result);
                        completeOperationLocked(generation, true);
                        scheduler.resumeEmission();
                        if (result.positionNanos() >= durationNanos) {
                            desiredPlaying = false;
                            finalTransition = setStatusLocked(PlaybackStatus.ENDED);
                        } else if (!desiredPlaying) {
                            finalTransition = setStatusLocked(PlaybackStatus.PAUSED);
                        } else {
                            clock.play(nowNanos.getAsLong());
                            finalTransition = setStatusLocked(PlaybackStatus.PLAYING);
                            scheduler.start();
                            scheduler.wake();
                        }
                        snapshot = snapshotLocked();
                    }
                    notifyBuffer(previousProgress, snapshot);
                    notifyStatus(finalTransition);
                    notifySeek(requestedPosition, snapshot);
                    return snapshot;
                }, commandExecutor)
                .exceptionallyCompose(failure -> cancelled(failure)
                        ? CompletableFuture.completedFuture(snapshot())
                        : failOperation(failure))
                .thenCompose(snapshot -> moveFailure.get() == null
                        ? CompletableFuture.completedFuture(snapshot)
                        : CompletableFuture.<PlaybackSnapshot>failedFuture(moveFailure.get()));
    }

    /**
     * Moves the viewer and selects the new world. A viewer that did not move
     * keeps the old world, which the seek then builds again. A viewer that
     * moved gets the new world even when a newer operation superseded this
     * one, because the operations after it wait for the settled world.
     */
    private CompletionStage<Void> changeWorld(
            WorldChange change,
            long generation,
            AtomicReference<Throwable> moveFailure) {
        if (!isCurrentOperation(generation)) {
            return CompletableFuture.failedFuture(new java.util.concurrent.CancellationException(
                    "world switch was superseded before the viewer moved"));
        }
        CompletionStage<Void> moving;
        try {
            moving = Objects.requireNonNull(change.move().get(), "move result");
        } catch (RuntimeException exception) {
            moving = CompletableFuture.failedFuture(exception);
        }
        return moving.handleAsync((ignored, failure) -> {
            try {
                if (failure != null) {
                    moveFailure.set(unwrap(failure));
                } else {
                    change.select().run();
                    bridge.viewWorld(change.world());
                }
                return null;
            } finally {
                change.settled().complete(null);
            }
        }, commandExecutor);
    }

    private BufferProgress applySeekResult(SeekEngine.SeekResult result) {
        BufferProgress previousProgress = lastProgress;
        clock.seekTo(result.positionNanos(), nowNanos.getAsLong());
        scheduler.sceneRebuilt();
        lastProgress = data.progress(Duration.ofNanos(result.positionNanos()));
        return previousProgress;
    }

    private CompletionStage<PlaybackSnapshot> failPreparation(Throwable failure) {
        FailureTransition transition;
        synchronized (stateLock) {
            transition = failLocked(failure);
        }
        finishFailure(transition);
        return CompletableFuture.failedFuture(unwrap(failure));
    }

    private CompletionStage<PlaybackSnapshot> failOperation(Throwable failure) {
        FailureTransition transition;
        synchronized (stateLock) {
            transition = failLocked(failure);
        }
        finishFailure(transition);
        return CompletableFuture.failedFuture(unwrap(failure));
    }

    private FailureTransition failLocked(Throwable failure) {
        if (isTerminal()) {
            return null;
        }
        desiredPlaying = false;
        operationActive = false;
        sceneValid = false;
        StatusTransition statusTransition = setStatusLocked(PlaybackStatus.FAILED);
        operationGeneration++;
        return new FailureTransition(statusTransition, unwrap(failure));
    }

    private void finishFailure(FailureTransition transition) {
        if (transition == null) {
            return;
        }
        notifyStatus(transition.statusTransition());
        scheduler.stop().thenRunAsync(() -> {
            RuntimeException cleanupFailure = null;
            try {
                closeResources();
            } catch (RuntimeException exception) {
                cleanupFailure = exception;
            }
            PlaybackSnapshot snapshot = snapshot();
            notifyCompleted(snapshot, PlaybackEndReason.FAILED, transition.failure());
            if (cleanupFailure != null) {
                if (transition.failure() != null && transition.failure() != cleanupFailure) {
                    cleanupFailure.addSuppressed(transition.failure());
                }
                throw cleanupFailure;
            }
        }, commandExecutor);
    }

    private StatusTransition setStatusLocked(PlaybackStatus next) {
        Objects.requireNonNull(next, "next");
        if (status == next) {
            return null;
        }
        PlaybackStatus previous = status;
        status = next;
        return new StatusTransition(previous, next, snapshotLocked());
    }

    private void notifyStatus(StatusTransition transition) {
        if (transition == null) {
            return;
        }
        simulate(transition.current(), transition.snapshot().speed());
        try {
            listener.onStatusChanged(
                    transition.previous(),
                    transition.current(),
                    transition.snapshot());
        } catch (RuntimeException ignored) {
            // Internal observers must not change timeline state.
        }
    }

    private void notifySpeed(SpeedTransition transition) {
        if (transition == null) {
            return;
        }
        simulate(transition.snapshot().status(), transition.current());
        try {
            listener.onSpeedChanged(
                    transition.previous(),
                    transition.current(),
                    transition.snapshot());
        } catch (RuntimeException ignored) {
            // Internal observers must not change timeline state.
        }
    }

    /**
     * Sets the simulation of the viewer's client: it runs while the playback
     * plays and at its speed, and stands in every other state. Done with every
     * status and speed change, so a client that lost its state, as after a
     * world change, gets it again with the next one.
     */
    private void simulate(PlaybackStatus status, PlaybackSpeed speed) {
        if (status == PlaybackStatus.CLOSED || status == PlaybackStatus.FAILED) {
            return;
        }
        bridge.simulate(status == PlaybackStatus.PLAYING, speed);
    }

    private void notifySeek(Duration requestedPosition, PlaybackSnapshot snapshot) {
        try {
            listener.onSeeked(requestedPosition, snapshot);
        } catch (RuntimeException ignored) {
            // Internal observers must not change timeline state.
        }
    }

    private void notifyBuffer(BufferProgress previous, PlaybackSnapshot snapshot) {
        BufferProgress current;
        synchronized (stateLock) {
            current = lastProgress;
        }
        if (previous.equals(current)) {
            return;
        }
        try {
            listener.onBufferChanged(snapshot);
        } catch (RuntimeException ignored) {
            // Internal observers must not change timeline state.
        }
    }

    private void notifyCompleted(PlaybackSnapshot snapshot, PlaybackEndReason reason, Throwable failure) {
        synchronized (stateLock) {
            if (completionNotified) {
                return;
            }
            completionNotified = true;
        }
        try {
            listener.onCompleted(snapshot, reason, failure);
        } catch (RuntimeException ignored) {
            // Internal observers must not change timeline state.
        }
    }

    private static Duration normalizeRequestedPosition(Duration target) {
        try {
            return Duration.ofNanos(Math.max(0L, target.toNanos()));
        } catch (ArithmeticException exception) {
            return target.isNegative()
                    ? Duration.ZERO
                    : Duration.ofNanos(Long.MAX_VALUE);
        }
    }

    private record StatusTransition(
            PlaybackStatus previous,
            PlaybackStatus current,
            PlaybackSnapshot snapshot) {
    }

    private record SpeedTransition(
            PlaybackSpeed previous,
            PlaybackSpeed current,
            PlaybackSnapshot snapshot) {
    }

    private record FailureTransition(StatusTransition statusTransition, Throwable failure) {
    }

    /**
     * A world change inside a seek.
     *
     * @param world the recorded world to show
     * @param move moves the viewer
     * @param select selects the new world once the viewer arrived
     * @param settled completes when the viewer's world is decided, either way
     */
    private record WorldChange(
            String world,
            Supplier<CompletionStage<Void>> move,
            Runnable select,
            CompletableFuture<Void> settled) {
    }

    private record OperationStart(
            long generation,
            boolean incrementalEligible,
            boolean superseded) {
    }

    private OperationStart startOperation(boolean considerIncremental) {
        synchronized (stateLock) {
            boolean superseded = operationActive;
            long generation = ++operationGeneration;
            boolean incrementalEligible = considerIncremental
                    && !superseded
                    && prepared
                    && sceneValid
                    && (status == PlaybackStatus.PLAYING
                            || status == PlaybackStatus.PAUSED);
            operationActive = true;
            if (superseded) {
                sceneValid = false;
            }
            return new OperationStart(
                    generation,
                    incrementalEligible,
                    superseded);
        }
    }

    private void completeOperationLocked(long generation, boolean validScene) {
        if (generation != operationGeneration) {
            return;
        }
        operationActive = false;
        sceneValid = validScene;
    }

    private void discardSupersededOperation(OperationStart operation) {
        if (operation.superseded()) {
            bridge.discardQueuedReplayPackets();
        }
    }

    private boolean isCurrentOperation(long generation) {
        synchronized (stateLock) {
            return isCurrentOperationLocked(generation);
        }
    }

    private boolean isCurrentOperationLocked(long generation) {
        return generation == operationGeneration && !isTerminal();
    }

    private static boolean cancelled(Throwable failure) {
        return unwrap(failure) instanceof java.util.concurrent.CancellationException;
    }

    private boolean isTerminal() {
        return closed
                || status == PlaybackStatus.CLOSED
                || status == PlaybackStatus.FAILED;
    }

    private CompletionStage<PlaybackSnapshot> failedTerminal() {
        return CompletableFuture.failedFuture(
                new IllegalStateException("playback timeline is terminal"));
    }

    private PlaybackSnapshot snapshotLocked() {
        long positionNanos = clock.positionNanos(nowNanos.getAsLong());
        return new PlaybackSnapshot(
                Duration.ofNanos(positionNanos),
                Duration.ofNanos(durationNanos),
                clock.speed(),
                status,
                lastProgress.bufferedBehind(),
                lastProgress.bufferedAhead());
    }

    private void closeResources() {
        synchronized (stateLock) {
            if (resourcesClosed) {
                return;
            }
            resourcesClosed = true;
        }
        RuntimeException failure = null;
        try {
            data.close();
        } catch (RuntimeException exception) {
            failure = exception;
        }
        try {
            bridge.close();
        } catch (RuntimeException exception) {
            if (failure == null) {
                failure = exception;
            } else {
                failure.addSuppressed(exception);
            }
        }
        if (failure != null) {
            throw failure;
        }
    }

    private <T> CompletionStage<T> enqueueAsync(Supplier<CompletionStage<T>> action) {
        CompletableFuture<T> result = new CompletableFuture<>();
        try {
            commandExecutor.execute(() -> {
                try {
                    action.get().whenComplete((value, failure) -> {
                        if (failure == null) {
                            result.complete(value);
                        } else {
                            result.completeExceptionally(unwrap(failure));
                        }
                    });
                } catch (RuntimeException exception) {
                    result.completeExceptionally(exception);
                }
            });
        } catch (RuntimeException exception) {
            result.completeExceptionally(exception);
        }
        return result;
    }

    private static long toNanos(Duration value, String name) {
        Objects.requireNonNull(value, name);
        try {
            return value.toNanos();
        } catch (ArithmeticException exception) {
            throw new IllegalArgumentException(name + " exceeds nanosecond range", exception);
        }
    }

    private static Throwable unwrap(Throwable failure) {
        if (failure instanceof java.util.concurrent.CompletionException completion
                && completion.getCause() != null) {
            return completion.getCause();
        }
        return failure;
    }

    /** Serializes state-changing callbacks while retaining the supplied execution context. */
    private static final class SerialExecutor implements Executor {
        private final Executor delegate;
        private final ArrayDeque<Runnable> queue = new ArrayDeque<>();
        private boolean running;

        private SerialExecutor(Executor delegate) {
            this.delegate = delegate;
        }

        @Override
        public void execute(Runnable command) {
            Objects.requireNonNull(command, "command");
            synchronized (queue) {
                queue.addLast(command);
                if (running) {
                    return;
                }
                running = true;
            }
            scheduleNext();
        }

        private void scheduleNext() {
            Runnable next;
            synchronized (queue) {
                next = queue.pollFirst();
                if (next == null) {
                    running = false;
                    return;
                }
            }
            try {
                delegate.execute(() -> {
                    try {
                        next.run();
                    } finally {
                        scheduleNext();
                    }
                });
            } catch (RuntimeException exception) {
                synchronized (queue) {
                    running = false;
                }
                throw exception;
            }
        }
    }

    private final class SchedulerListener implements PacketScheduler.Listener {
        @Override
        public void onBuffering(PlaybackObserver.BufferingCause cause) {
            commandExecutor.execute(() -> {
                StatusTransition transition = null;
                synchronized (stateLock) {
                    if (!isTerminal() && desiredPlaying) {
                        clock.pause(nowNanos.getAsLong());
                        transition = setStatusLocked(PlaybackStatus.BUFFERING);
                    }
                }
                if (transition != null) {
                    observer.bufferingCause(cause);
                }
                notifyStatus(transition);
            });
        }

        @Override
        public void onBufferReady() {
            commandExecutor.execute(() -> {
                scheduler.acknowledgeBufferReady();
                StatusTransition transition = null;
                synchronized (stateLock) {
                    if (!isTerminal()
                            && desiredPlaying
                            && (status == PlaybackStatus.BUFFERING
                            || status == PlaybackStatus.PAUSED)) {
                        clock.play(nowNanos.getAsLong());
                        transition = setStatusLocked(PlaybackStatus.PLAYING);
                    }
                }
                notifyStatus(transition);
            });
        }

        @Override
        public boolean shouldContinueBuffering() {
            synchronized (stateLock) {
                return !isTerminal() && desiredPlaying;
            }
        }

        @Override
        public void onEnded() {
            commandExecutor.execute(() -> {
                // The session stays open at its end: the viewer may seek back.
                StatusTransition transition = null;
                synchronized (stateLock) {
                    if (!isTerminal()) {
                        desiredPlaying = false;
                        clock.pause(nowNanos.getAsLong());
                        transition = setStatusLocked(PlaybackStatus.ENDED);
                    }
                }
                notifyStatus(transition);
            });
        }

        @Override
        public void onFailure(Throwable failure) {
            commandExecutor.execute(() -> {
                FailureTransition transition;
                synchronized (stateLock) {
                    transition = failLocked(failure);
                }
                finishFailure(transition);
            });
        }
    }
}
