package dev.voldechse.replayframework.core.playback;

import dev.voldechse.replayframework.adapter.playback.FrameCursor;
import dev.voldechse.replayframework.adapter.playback.ShownPosition;
import dev.voldechse.replayframework.adapter.playback.ViewerStream;

import dev.voldechse.replayframework.adapter.PlaybackEmissionMode;
import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.core.playback.buffer.PrefetchPlanner;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import dev.voldechse.replayframework.format.index.ReplayIndex;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

/** Reconstructs one viewer view from a floor checkpoint and replay deltas. */
final class SeekEngine {

    private final BarrierTimeline barriers;
    private final long durationNanos;
    private final PlaybackTimeline.PlaybackData data;
    private final ViewerStream bridge;
    private final Executor continuationExecutor;

    SeekEngine(
            ReplayIndex index,
            Duration duration,
            PlaybackTimeline.PlaybackData data,
            ViewerStream bridge,
            Executor continuationExecutor) {
        this(BarrierTimeline.from(index), duration, data, bridge, continuationExecutor);
    }

    SeekEngine(
            BarrierTimeline barriers,
            Duration duration,
            PlaybackTimeline.PlaybackData data,
            ViewerStream bridge,
            Executor continuationExecutor) {
        this.barriers = Objects.requireNonNull(barriers, "barriers");
        this.durationNanos = toNanos(duration, "duration");
        if (durationNanos < 0L) {
            throw new IllegalArgumentException("duration must not be negative");
        }
        this.data = Objects.requireNonNull(data, "data");
        this.bridge = Objects.requireNonNull(bridge, "bridge");
        this.continuationExecutor = Objects.requireNonNull(
                continuationExecutor,
                "continuationExecutor");
    }

    CompletionStage<SeekResult> seekTo(
            Duration target,
            PlaybackSpeed speed,
            boolean resumeAfterSeek,
            BooleanSupplier operationCurrent) {
        return seekTo(target, speed, resumeAfterSeek, false, operationCurrent);
    }

    CompletionStage<SeekResult> seekTo(
            Duration target,
            PlaybackSpeed speed,
            boolean resumeAfterSeek,
            boolean allowIncremental,
            BooleanSupplier operationCurrent) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(speed, "speed");
        Objects.requireNonNull(operationCurrent, "operationCurrent");
        if (!operationCurrent.getAsBoolean()) {
            return cancelled();
        }
        final long targetNanos;
        try {
            targetNanos = clamp(target.toNanos());
        } catch (ArithmeticException exception) {
            return CompletableFuture.failedFuture(
                    new IllegalArgumentException("target exceeds nanosecond range", exception));
        }

        BarrierTimeline.Barrier barrier =
                barriers.seekFloor(Duration.ofNanos(targetNanos)).orElse(null);
        if (barrier == null) {
            return CompletableFuture.failedFuture(
                    new IllegalStateException("replay has no floor checkpoint"));
        }
        ShownPosition shown = bridge.shownPosition();
        boolean incremental = allowIncremental && canSeekIncrementally(barrier, targetNanos, shown);

        CompletionStage<PlaybackTimeline.BufferProgress> availability;
        try {
            availability = Objects.requireNonNull(
                    data.ensureAvailable(
                            Duration.ofNanos(targetNanos),
                            speed,
                            PrefetchPlanner.Direction.SEEK),
                    "ensureAvailable result");
        } catch (RuntimeException exception) {
            return CompletableFuture.failedFuture(exception);
        }

        return availability.thenCompose(ignored -> {
                    requireCurrent(operationCurrent);
                    return incremental
                            ? loadIncrementalFrames(
                                    targetNanos,
                                    shown.cursor())
                            : loadFrames(barrier, targetNanos);
                })
                .thenComposeAsync(
                        frames -> apply(
                                barrier,
                                targetNanos,
                                frames,
                                resumeAfterSeek,
                                operationCurrent),
                        continuationExecutor);
    }

    private CompletionStage<LoadedFrames> loadFrames(
            BarrierTimeline.Barrier barrier,
            long targetNanos) {
        Duration targetEnd = Duration.ofNanos(inclusiveEnd(targetNanos));
        CompletionStage<List<RawPacketFrame>> checkpointFrames = Objects.requireNonNull(
                data.checkpointFrames(barrier),
                "checkpointFrames result");
        CompletionStage<List<RawPacketFrame>> deltaFrames = Objects.requireNonNull(
                data.framesAfter(barrier, targetEnd),
                "framesAfter result");
        return checkpointFrames.thenCombineAsync(
                deltaFrames,
                (checkpoint, deltas) -> {
                    List<RawPacketFrame> result = new ArrayList<>(
                            checkpoint.size() + deltas.size());
                    result.addAll(checkpoint);
                    result.addAll(deltas);
                    return new LoadedFrames(
                            List.copyOf(checkpoint),
                            List.copyOf(deltas),
                            List.copyOf(result),
                            true);
                },
                continuationExecutor);
    }

    private CompletionStage<LoadedFrames> loadIncrementalFrames(
            long targetNanos,
            FrameCursor cursor) {
        Duration start = Duration.ofNanos(Math.max(0L, cursor.elapsedNanos()));
        Duration targetEnd = Duration.ofNanos(inclusiveEnd(targetNanos));
        CompletionStage<List<RawPacketFrame>> deltaFrames = Objects.requireNonNull(
                data.framesBetween(start, targetEnd),
                "framesBetween result");
        return deltaFrames.thenApplyAsync(frames -> {
            List<RawPacketFrame> deltas = frames.stream()
                    .map(frame -> Objects.requireNonNull(frame, "frames contains null"))
                    .filter(cursor::isBefore)
                    .filter(frame -> frame.elapsedNanos() <= targetNanos)
                    .toList();
            return new LoadedFrames(List.of(), deltas, deltas, false);
        }, continuationExecutor);
    }

    private CompletionStage<SeekResult> apply(
            BarrierTimeline.Barrier barrier,
            long targetNanos,
            LoadedFrames loadedFrames,
            boolean resumeAfterSeek,
            BooleanSupplier operationCurrent) {
        requireCurrent(operationCurrent);
        FrameCursor cursor = loadedFrames.fullRebuild()
                ? FrameCursor.START
                : bridge.shownPosition().cursor();
        FrameCursor last = cursor;
        for (RawPacketFrame frame : loadedFrames.deltaFrames()) {
            if (last.isBefore(frame)) {
                last = FrameCursor.at(frame);
            }
        }
        if (loadedFrames.fullRebuild() && loadedFrames.deltaFrames().isEmpty()) {
            // The checkpoint body already represents every frame at this
            // timestamp. Skip them instead of replaying the segment frames
            // that precede the checkpoint body offset.
            last = FrameCursor.afterAllAt(barrier.elapsedNanos());
        }
        ShownPosition through = new ShownPosition(targetNanos, last);
        if (loadedFrames.fullRebuild()) {
            bridge.rebuild(loadedFrames.frames(), through);
        } else {
            // An incremental seek without new frames keeps the previous cursor:
            // resetting it to the checkpoint would replay frames that the
            // viewer already received.
            bridge.show(loadedFrames.deltaFrames(), PlaybackEmissionMode.RECONSTRUCTION, through);
        }
        return bridge.awaitOutboundIdle().thenApply(ignored -> {
            requireCurrent(operationCurrent);
            boolean atEnd = targetNanos >= durationNanos;
            return new SeekResult(targetNanos, atEnd || !resumeAfterSeek);
        });
    }

    private boolean canSeekIncrementally(
            BarrierTimeline.Barrier targetBarrier,
            long targetNanos,
            ShownPosition shown) {
        if (targetNanos <= shown.positionNanos()
                || shown.cursor().elapsedNanos() < 0L
                || shown.cursor().elapsedNanos() > shown.positionNanos()) {
            return false;
        }
        BarrierTimeline.Barrier currentBarrier = barriers.seekFloor(
                        Duration.ofNanos(shown.positionNanos()))
                .orElse(null);
        return targetBarrier.equals(currentBarrier);
    }

    private long clamp(long value) {
        return Math.max(0L, Math.min(durationNanos, value));
    }

    private long inclusiveEnd(long targetNanos) {
        return targetNanos == Long.MAX_VALUE ? Long.MAX_VALUE : targetNanos + 1L;
    }

    private static long toNanos(Duration value, String name) {
        Objects.requireNonNull(value, name);
        try {
            return value.toNanos();
        } catch (ArithmeticException exception) {
            throw new IllegalArgumentException(name + " exceeds nanosecond range", exception);
        }
    }

    record SeekResult(long positionNanos, boolean paused) {

        SeekResult {
            if (positionNanos < 0L) {
                throw new IllegalArgumentException("positionNanos must not be negative");
            }
        }
    }

    private static void requireCurrent(BooleanSupplier operationCurrent) {
        if (!operationCurrent.getAsBoolean()) {
            throw new CancellationException("seek was superseded by a newer operation");
        }
    }

    private static <T> CompletionStage<T> cancelled() {
        return CompletableFuture.failedFuture(
                new CancellationException("seek was superseded by a newer operation"));
    }

    private record LoadedFrames(
            List<RawPacketFrame> checkpointFrames,
            List<RawPacketFrame> deltaFrames,
            List<RawPacketFrame> frames,
            boolean fullRebuild) {

        private LoadedFrames {
            Objects.requireNonNull(checkpointFrames, "checkpointFrames");
            Objects.requireNonNull(deltaFrames, "deltaFrames");
            Objects.requireNonNull(frames, "frames");
        }
    }
}
