package dev.voldechse.replayframework.core.recording;

import dev.voldechse.replayframework.adapter.CheckpointEncoder;
import dev.voldechse.replayframework.core.recording.WriterFailures.AdapterCheckpointException;
import dev.voldechse.replayframework.core.recording.WriterFailures.CorruptWriterException;
import dev.voldechse.replayframework.format.RawPacketFrame;
import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

/**
 * Writes the checkpoint barriers of a recording: the first one, which
 * starts the recording, and each one the scheduler asks for.
 *
 * <p>A barrier is taken over a window. The adapter detaches part of the
 * state at the window's opening point and the rest by its closing point, over
 * several ticks. The frames the recording captured meanwhile are written to
 * the stream as usual and also folded into the checkpoint, so it describes
 * the closing point, where the barrier lies. The first barrier is the
 * exception: its window is not part of the recording, which starts at the
 * closing point, so its frames are folded in and not written to the stream.</p>
 *
 * <p>Owned by the appender's writer thread.</p>
 */
final class CheckpointBarrierWriter {
    private final CheckpointScheduler scheduler;
    private final TrackSet tracks;
    /** How long a capture may take; spreading a large scope over ticks is slow by design. */
    private static final java.time.Duration CAPTURE_TIMEOUT = java.time.Duration.ofMinutes(2);
    private static final java.time.Duration POLL = java.time.Duration.ofMillis(20);
    /** How long a capture may still finish after the recording was told to stop. */
    private static final java.time.Duration STOP_GRACE = java.time.Duration.ofSeconds(2);
    private final LongSupplier recordingStartCaptureTimeNanos;
    private final BooleanSupplier stopRequested;

    CheckpointBarrierWriter(
            CheckpointScheduler scheduler,
            TrackSet tracks,
            LongSupplier recordingStartCaptureTimeNanos,
            BooleanSupplier stopRequested) {
        this.stopRequested = Objects.requireNonNull(stopRequested, "stopRequested");
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.tracks = Objects.requireNonNull(tracks, "tracks");
        this.recordingStartCaptureTimeNanos =
                Objects.requireNonNull(recordingStartCaptureTimeNanos, "recordingStartCaptureTimeNanos");
    }

    /** The barrier due after the last written packet, if any. */
    Optional<CheckpointEncoder.CheckpointRequest> due(long lastElapsedNanos, long lastServerTick) {
        return scheduler.dueForElapsed(lastElapsedNanos, lastServerTick);
    }

    /**
     * Captures and writes the first barrier. The recording starts at its
     * closing point.
     *
     * @return the frames written to the checkpoints
     */
    List<RawPacketFrame> writeFirst(Window window) throws IOException {
        CheckpointEncoder.CheckpointCapture capture = awaitCapture(scheduler.first(), window);
        requireWindow(capture);
        window.skipThrough(capture.opening());
        List<TrackSet.Folded> folded = window.foldThrough(capture.closing(), false);
        window.start(capture.closing().captureTimeNanos());
        return writeBarrier(capture, 0L, folded);
    }

    /**
     * Captures and writes a requested barrier.
     *
     * @param request the barrier the scheduler asked for
     * @param window the stream the barrier's window lies in
     * @return the frames written to the checkpoints
     */
    List<RawPacketFrame> write(CheckpointEncoder.CheckpointRequest request, Window window)
            throws IOException {
        CheckpointEncoder.CheckpointCapture capture = awaitCapture(request, window);
        requireWindow(capture);
        long elapsedNanos;
        try {
            elapsedNanos = Math.subtractExact(
                    capture.closing().captureTimeNanos(), recordingStartCaptureTimeNanos.getAsLong());
        } catch (ArithmeticException overflow) {
            throw new CorruptWriterException(
                    new IllegalArgumentException("checkpoint capture time cannot be rebased", overflow));
        }
        window.streamThrough(capture.opening());
        List<TrackSet.Folded> folded = window.foldThrough(capture.closing(), true);
        return writeBarrier(capture, elapsedNanos, folded);
    }

    private List<RawPacketFrame> writeBarrier(
            CheckpointEncoder.CheckpointCapture capture, long elapsedNanos, List<TrackSet.Folded> folded)
            throws IOException {
        int ordinal = scheduler.nextOrdinal();
        long serverTick = capture.closing().serverTick();
        List<RawPacketFrame> written = tracks.writeBarrier(
                ordinal,
                elapsedNanos,
                serverTick,
                capture.initializationFrames(),
                capture.subjects(),
                capture.blockStates(),
                folded);
        try {
            scheduler.markWritten(ordinal, elapsedNanos, serverTick);
        } catch (IllegalArgumentException invariantFailure) {
            throw new CorruptWriterException(invariantFailure);
        }
        return written;
    }

    private static void requireWindow(CheckpointEncoder.CheckpointCapture capture) {
        if (capture == null) {
            throw new CorruptWriterException(
                    new IllegalArgumentException("checkpoint encoder returned null capture"));
        }
        if (isBefore(capture.closing(), capture.opening())) {
            throw new CorruptWriterException(
                    new IllegalArgumentException("checkpoint window closes before it opens"));
        }
    }

    private static boolean isBefore(CheckpointEncoder.CapturePoint point, CheckpointEncoder.CapturePoint other) {
        return point.captureTimeNanos() < other.captureTimeNanos()
                || (point.captureTimeNanos() == other.captureTimeNanos() && point.serverTick() < other.serverTick())
                || (point.captureTimeNanos() == other.captureTimeNanos()
                && point.serverTick() == other.serverTick() && point.sequence() < other.sequence());
    }

    /**
     * Waits for the adapter's capture, which needs the server thread over
     * several ticks, and keeps what the recording captures meanwhile out of the
     * queue. The wait ends when the recording was stopped meanwhile and a grace
     * period passed (a server that shuts down blocks that thread, so the capture
     * would never finish) or after {@link #CAPTURE_TIMEOUT}.
     *
     * @throws Abandoned when the recording was stopped before the capture finished
     */
    private CheckpointEncoder.CheckpointCapture awaitCapture(
            CheckpointEncoder.CheckpointRequest request, Window window) {
        CompletableFuture<CheckpointEncoder.CheckpointCapture> capture =
                scheduler.capture(request).toCompletableFuture();
        long deadline = System.nanoTime() + CAPTURE_TIMEOUT.toNanos();
        long stoppedAt = 0L;
        try {
            while (true) {
                window.hold();
                try {
                    return capture.get(POLL.toMillis(), TimeUnit.MILLISECONDS);
                } catch (TimeoutException pending) {
                    long now = System.nanoTime();
                    if (stoppedAt == 0L && stopRequested.getAsBoolean()) {
                        stoppedAt = now;
                    }
                    if (stoppedAt != 0L && now - stoppedAt > STOP_GRACE.toNanos()) {
                        throw new Abandoned();
                    }
                    if (now - deadline > 0L) {
                        throw new AdapterCheckpointException(pending);
                    }
                }
            }
        } catch (ExecutionException exception) {
            throw new AdapterCheckpointException(WriterFailures.unwrap(exception));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AdapterCheckpointException(interrupted);
        } catch (CancellationException | CompletionException exception) {
            throw new AdapterCheckpointException(WriterFailures.unwrap(exception));
        }
    }

    /** Forgets the requested barrier after {@link Abandoned}. */
    void abandon() {
        scheduler.abandonPending();
    }

    /** The recording ended before a requested barrier could be captured; it is left out. */
    static final class Abandoned extends RuntimeException {
        private Abandoned() {
            super("checkpoint abandoned: the recording is ending", null, false, false);
        }
    }

    /**
     * The stream a barrier's window lies in. Packets the recording captured
     * wait here, in capture order, until the window's points are known.
     */
    interface Window {
        /** Takes what has been captured so far out of the session queue. */
        void hold();

        /** Leaves out the packets captured up to the point, which precede the recording. */
        void skipThrough(CheckpointEncoder.CapturePoint point);

        /** Writes the packets captured up to the point to the stream. */
        void streamThrough(CheckpointEncoder.CapturePoint point) throws IOException;

        /**
         * Takes the packets captured up to the point as the frames of the
         * window, per track, and writes them to the stream when asked to.
         */
        List<TrackSet.Folded> foldThrough(CheckpointEncoder.CapturePoint point, boolean stream)
                throws IOException;

        /** Makes the point in time the recording's start, which rebases every later frame. */
        void start(long captureTimeNanos);
    }
}
