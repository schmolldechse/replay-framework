package dev.voldechse.replayframework.core.playback;

import dev.voldechse.replayframework.adapter.playback.ViewerStream;

import dev.voldechse.replayframework.api.playback.PlaybackBufferOptions;
import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.core.playback.buffer.PrefetchPlanner;
import dev.voldechse.replayframework.core.playback.metrics.PlaybackObserver;
import dev.voldechse.replayframework.core.playback.metrics.PlaybackObserver.BufferingCause;
import dev.voldechse.replayframework.format.RawPacketFrame;

import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.LockSupport;

/**
 * Schedules due replay frames on one virtual worker.
 *
 * <p>Playing waits for two things: replay data that is not in memory yet,
 * and the viewer's connection. When the oldest operation queued for the
 * viewer waited longer than {@link PlaybackBufferOptions#maximumOutboundDelay()},
 * the playback buffers until the viewer received what was sent, so the
 * scene the viewer sees never falls further behind the timeline.</p>
 */
final class PacketScheduler {

    /** Last segment frame accepted by the observer bridge. */
    record Cursor(long elapsedNanos, long serverTick, int sequence) {
        Cursor {
            if (elapsedNanos < -1L || serverTick < -1L || sequence < -1) {
                throw new IllegalArgumentException("cursor coordinates must be at least -1");
            }
        }

        boolean isBefore(RawPacketFrame frame) {
            Objects.requireNonNull(frame, "frame");
            if (elapsedNanos < 0L || frame.elapsedNanos() != elapsedNanos) {
                return elapsedNanos < 0L || frame.elapsedNanos() > elapsedNanos;
            }
            if (frame.serverTick() != serverTick) {
                return frame.serverTick() > serverTick;
            }
            return frame.sequence() > sequence;
        }

        /**
         * A cursor after every frame at one replay time.
         *
         * <p>A full rebuild without delta frames has already applied the
         * checkpoint body for that time. The segment may still contain frames
         * at the same timestamp before the checkpoint body offset; this cursor
         * keeps them out of the next scheduler pass.</p>
         */
        static Cursor afterAllAt(long elapsedNanos) {
            return new Cursor(elapsedNanos, Long.MAX_VALUE, Integer.MAX_VALUE);
        }
    }

    interface Listener {
        void onBuffering(BufferingCause cause);

        void onBufferReady();

        boolean shouldContinueBuffering();

        void onEnded();

        void onFailure(Throwable failure);
    }

    private static final long PARK_NANOS = 1_000_000L;
    private static final int MAX_FRAMES_PER_BATCH = 1024;
    private static final Comparator<RawPacketFrame> FRAME_ORDER = Comparator
            .comparingLong(RawPacketFrame::elapsedNanos)
            .thenComparingLong(RawPacketFrame::serverTick)
            .thenComparingInt(RawPacketFrame::sequence);

    private final PlaybackClock clock;
    private final PlaybackTimeline.PlaybackData data;
    private final ViewerStream bridge;
    private final Listener listener;
    private final PlaybackObserver observer;
    private final long prefetchRefreshNanos;
    private final long maximumOutboundDelayNanos;
    private final AtomicBoolean availabilityPending = new AtomicBoolean();
    private final AtomicBoolean framesPending = new AtomicBoolean();
    private final AtomicBoolean bufferReadyPending = new AtomicBoolean();
    private final AtomicBoolean minimumResumeSatisfied = new AtomicBoolean();
    private final AtomicBoolean failureReported = new AtomicBoolean();
    private final AtomicBoolean endedReported = new AtomicBoolean();
    private final Object lifecycleLock = new Object();
    private final Object cursorLock = new Object();
    private volatile boolean stopped;
    private volatile boolean emissionSuspended;
    private volatile Thread worker;
    private volatile long nextPrefetchPositionNanos = Long.MIN_VALUE;
    private CompletableFuture<Void> stopCompletion = new CompletableFuture<>();
    private long cursorElapsedNanos = -1L;
    private long cursorServerTick = -1L;
    private int cursorSequence = -1;

    PacketScheduler(
            PlaybackClock clock,
            PlaybackTimeline.PlaybackData data,
            ViewerStream bridge,
            Listener listener) {
        this(clock, data, bridge, listener, PlaybackBufferOptions.builder().build(), PlaybackObserver.NONE);
    }

    PacketScheduler(
            PlaybackClock clock,
            PlaybackTimeline.PlaybackData data,
            ViewerStream bridge,
            Listener listener,
            PlaybackBufferOptions options,
            PlaybackObserver observer) {
        this.observer = Objects.requireNonNull(observer, "observer");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.data = Objects.requireNonNull(data, "data");
        this.bridge = Objects.requireNonNull(bridge, "bridge");
        this.listener = Objects.requireNonNull(listener, "listener");
        Objects.requireNonNull(options, "options");
        this.prefetchRefreshNanos = Math.max(1L, options.preloadAhead().toNanos() / 2L);
        this.maximumOutboundDelayNanos = options.maximumOutboundDelay().toNanos();
    }

    void start() {
        synchronized (lifecycleLock) {
            if (stopped || worker != null) {
                return;
            }
            worker = Thread.startVirtualThread(this::runLoop);
        }
    }

    void wake() {
        Thread currentWorker = worker;
        if (currentWorker != null) {
            LockSupport.unpark(currentWorker);
        }
    }

    void acknowledgeBufferReady() {
        bufferReadyPending.set(false);
    }

    void suspendEmission() {
        emissionSuspended = true;
        invalidatePrefetch();
    }

    void resumeEmission() {
        emissionSuspended = false;
        wake();
    }

    CompletionStage<Void> stop() {
        synchronized (lifecycleLock) {
            if (!stopped) {
                stopped = true;
                wake();
            }
            if (worker == null) {
                stopCompletion.complete(null);
            }
        }
        return stopCompletion;
    }

    void resetCursor(
            List<RawPacketFrame> emittedDeltaFrames,
            long checkpointNanos,
            boolean fullRebuild) {
        Objects.requireNonNull(emittedDeltaFrames, "emittedDeltaFrames");
        if (checkpointNanos < 0L) {
            throw new IllegalArgumentException("checkpointNanos must not be negative");
        }
        endedReported.set(false);
        invalidatePrefetch();
        RawPacketFrame last = emittedDeltaFrames.stream()
                .max(FRAME_ORDER)
                .orElse(null);
        synchronized (cursorLock) {
            if (last != null) {
                cursorElapsedNanos = last.elapsedNanos();
                cursorServerTick = last.serverTick();
                cursorSequence = last.sequence();
                return;
            }
            if (fullRebuild) {
                // The checkpoint body already represents every frame at this
                // timestamp. Skip them instead of replaying the segment frames
                // that precede the checkpoint body offset.
                Cursor afterCheckpoint = Cursor.afterAllAt(checkpointNanos);
                cursorElapsedNanos = afterCheckpoint.elapsedNanos();
                cursorServerTick = afterCheckpoint.serverTick();
                cursorSequence = afterCheckpoint.sequence();
            }
            // An incremental seek without new frames keeps the previous
            // cursor: resetting it to the checkpoint would replay frames that
            // the viewer already received.
        }
    }

    Cursor cursor() {
        synchronized (cursorLock) {
            return new Cursor(cursorElapsedNanos, cursorServerTick, cursorSequence);
        }
    }

    void runOnce(long nowNanos) {
        if (stopped || emissionSuspended) {
            return;
        }
        if (clock.playing()) {
            bufferReadyPending.set(false);
            if (viewerBehind()) {
                // The clock stops; the frames due wait until the viewer caught up.
                listener.onBuffering(BufferingCause.VIEWER);
                return;
            }
        }
        if (!clock.playing()) {
            if (!shouldContinueBuffering()) {
                bufferReadyPending.set(false);
                return;
            }
            if (bufferReadyPending.get()
                    || availabilityPending.get()
                    || framesPending.get()) {
                return;
            }
        }
        long positionNanos = clock.positionNanos(nowNanos);
        Duration position = Duration.ofNanos(positionNanos);
        if (!clock.playing() && !minimumResumeSatisfied.get()) {
            // While buffering the position stands still, so the refresh by
            // position would never ask again: ask until enough is loaded.
            nextPrefetchPositionNanos = Long.MIN_VALUE;
        }
        requestPrefetch(position);
        if (stopped) {
            return;
        }

        if (!framesPending.compareAndSet(false, true)) {
            return;
        }
        CompletionStage<List<RawPacketFrame>> frames;
        long queryStart = System.nanoTime();
        try {
            frames = Objects.requireNonNull(
                    data.framesBetween(
                            cursorStart(),
                            Duration.ofNanos(inclusiveEnd(positionNanos))),
                    "framesBetween result");
        } catch (RuntimeException exception) {
            framesPending.set(false);
            reportFailure(exception);
            return;
        }
        if (!frames.toCompletableFuture().isDone()) {
            // PlaybackBuffer completes an in-memory frame range immediately.
            // A pending stage therefore denotes an actual segment load rather
            // than executor scheduling latency.
            listener.onBuffering(BufferingCause.DATA);
        } else {
            List<RawPacketFrame> answered = frames.toCompletableFuture().getNow(null);
            observer.framesQueried(System.nanoTime() - queryStart, answered == null ? 0 : answered.size());
        }
        frames.whenComplete((availableFrames, failure) -> {
            framesPending.set(false);
            if (failure != null) {
                reportFailure(unwrap(failure));
                return;
            }
            try {
                if (!clock.playing()) {
                    if (!shouldContinueBuffering()) {
                        wake();
                        return;
                    }
                    if (resumeSatisfied(position)) {
                        signalBufferReady();
                    }
                }
                boolean complete = emit(availableFrames, positionNanos);
                if (complete
                        && positionNanos >= clock.durationNanos()
                        && endedReported.compareAndSet(false, true)) {
                    listener.onEnded();
                }
            } catch (RuntimeException exception) {
                reportFailure(exception);
            }
            wake();
        });
    }

    /**
     * Whether enough is loaded ahead to resume. The last prefetch result may
     * be older than the loads that completed since, so the buffer is asked
     * directly when that result said no.
     */
    private boolean resumeSatisfied(Duration position) {
        if (minimumResumeSatisfied.get()) {
            return true;
        }
        try {
            boolean satisfied = data.progress(position).minimumResumeSatisfied();
            if (satisfied) {
                minimumResumeSatisfied.set(true);
            }
            return satisfied;
        } catch (RuntimeException exception) {
            return false;
        }
    }

    void invalidatePrefetch() {
        nextPrefetchPositionNanos = Long.MIN_VALUE;
        minimumResumeSatisfied.set(false);
        wake();
    }

    private void requestPrefetch(Duration position) {
        long positionNanos = position.toNanos();
        if (positionNanos < nextPrefetchPositionNanos) {
            return;
        }
        if (!availabilityPending.compareAndSet(false, true)) {
            return;
        }
        nextPrefetchPositionNanos = saturatingAdd(positionNanos, prefetchRefreshNanos);
        CompletionStage<PlaybackTimeline.BufferProgress> availability;
        try {
            availability = Objects.requireNonNull(
                    data.ensureAvailable(
                            position,
                            clock.speed(),
                            PrefetchPlanner.Direction.FORWARD),
                    "ensureAvailable result");
        } catch (RuntimeException exception) {
            availabilityPending.set(false);
            reportFailure(exception);
            return;
        }
        availability.whenComplete((progress, failure) -> {
            availabilityPending.set(false);
            if (failure != null) {
                reportFailure(unwrap(failure));
            } else {
                minimumResumeSatisfied.set(progress.minimumResumeSatisfied());
                if (!clock.playing()
                        && shouldContinueBuffering()
                        && progress.minimumResumeSatisfied()) {
                    signalBufferReady();
                }
                wake();
            }
        });
    }

    /** Whether the oldest operation queued for the viewer waited longer than allowed. */
    private boolean viewerBehind() {
        return bridge.outboundBacklog().oldestWait().toNanos() > maximumOutboundDelayNanos;
    }

    /** Whether the viewer's connection accepted everything sent so far. */
    private boolean viewerCaughtUp() {
        return bridge.outboundBacklog().operations() == 0;
    }

    private void signalBufferReady() {
        if (!clock.playing()
                && shouldContinueBuffering()
                && viewerCaughtUp()
                && bufferReadyPending.compareAndSet(false, true)) {
            listener.onBufferReady();
        }
    }

    private boolean shouldContinueBuffering() {
        return listener.shouldContinueBuffering();
    }

    private void runLoop() {
        try {
            while (!stopped) {
                runOnce(clock.nowNanos());
                LockSupport.parkNanos(PARK_NANOS);
            }
        } catch (RuntimeException exception) {
            reportFailure(exception);
        } finally {
            synchronized (lifecycleLock) {
                worker = null;
                stopCompletion.complete(null);
            }
        }
    }

    private boolean emit(List<RawPacketFrame> frames, long positionNanos) {
        Objects.requireNonNull(frames, "frames");
        List<RawPacketFrame> ordered = frames.stream()
                .map(frame -> Objects.requireNonNull(frame, "frames contains null"))
                .sorted(FRAME_ORDER)
                .toList();
        int emitted = 0;
        for (RawPacketFrame frame : ordered) {
            if (stopped || emissionSuspended) {
                return false;
            }
            if (frame.elapsedNanos() > positionNanos) {
                continue;
            }
            if (!isAfterCursor(frame)) {
                continue;
            }
            if (emitted == MAX_FRAMES_PER_BATCH) {
                reportEmitted(emitted, positionNanos);
                return false;
            }
            bridge.send(frame);
            synchronized (cursorLock) {
                cursorElapsedNanos = frame.elapsedNanos();
                cursorServerTick = frame.serverTick();
                cursorSequence = frame.sequence();
            }
            emitted++;
        }
        reportEmitted(emitted, positionNanos);
        return true;
    }

    private void reportEmitted(int emitted, long positionNanos) {
        if (emitted > 0) {
            observer.framesEmitted(emitted, positionNanos - cursor().elapsedNanos());
        }
    }

    private boolean isAfterCursor(RawPacketFrame frame) {
        synchronized (cursorLock) {
            if (cursorElapsedNanos < 0L || frame.elapsedNanos() != cursorElapsedNanos) {
                return cursorElapsedNanos < 0L || frame.elapsedNanos() > cursorElapsedNanos;
            }
            if (frame.serverTick() != cursorServerTick) {
                return frame.serverTick() > cursorServerTick;
            }
            return frame.sequence() > cursorSequence;
        }
    }

    private Duration cursorStart() {
        long elapsedNanos = cursor().elapsedNanos();
        return elapsedNanos < 0L
                ? Duration.ZERO
                : Duration.ofNanos(elapsedNanos);
    }

    private long inclusiveEnd(long positionNanos) {
        if (positionNanos >= clock.durationNanos()) {
            return positionNanos;
        }
        return positionNanos + 1L;
    }

    private void reportFailure(Throwable failure) {
        if (failureReported.compareAndSet(false, true)) {
            listener.onFailure(failure);
            stop();
        }
    }

    private static Throwable unwrap(Throwable failure) {
        if (failure instanceof java.util.concurrent.CompletionException completion
                && completion.getCause() != null) {
            return completion.getCause();
        }
        return failure;
    }

    private static long saturatingAdd(long left, long right) {
        try {
            return Math.addExact(left, right);
        } catch (ArithmeticException exception) {
            return Long.MAX_VALUE;
        }
    }
}
