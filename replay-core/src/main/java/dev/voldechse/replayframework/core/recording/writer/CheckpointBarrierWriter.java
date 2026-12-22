package dev.voldechse.replayframework.core.recording.writer;

import dev.voldechse.replayframework.adapter.capture.CapturePoint;
import dev.voldechse.replayframework.adapter.checkpoint.BarrierCheckpointRequest;
import dev.voldechse.replayframework.adapter.checkpoint.BarrierCheckpointResult;
import dev.voldechse.replayframework.core.recording.track.TrackSet;
import dev.voldechse.replayframework.core.recording.track.WriterFailures;
import dev.voldechse.replayframework.core.recording.track.WriterFailures.AdapterCheckpointException;
import dev.voldechse.replayframework.core.recording.track.WriterFailures.CorruptWriterException;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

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
 * <p>A barrier lies within the recording. Once the recording has ended none is
 * requested, and one whose window did not close before the end is left out.</p>
 *
 * <p>Owned by the appender's writer thread.</p>
 */
final class CheckpointBarrierWriter {
    private final CheckpointScheduler scheduler;
    private final TrackSet tracks;
    /** How long a capture may take; spreading a large scope over ticks is slow by design. */
    private static final java.time.Duration CAPTURE_TIMEOUT = java.time.Duration.ofMinutes(2);
    private static final java.time.Duration POLL = java.time.Duration.ofMillis(20);
    private final LongSupplier recordingStartCaptureTimeNanos;
    private final Supplier<OptionalLong> end;

    /** @param end when the recording ended, empty while it runs */
    CheckpointBarrierWriter(
            CheckpointScheduler scheduler,
            TrackSet tracks,
            LongSupplier recordingStartCaptureTimeNanos,
            Supplier<OptionalLong> end) {
        this.end = Objects.requireNonNull(end, "end");
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.tracks = Objects.requireNonNull(tracks, "tracks");
        this.recordingStartCaptureTimeNanos =
                Objects.requireNonNull(recordingStartCaptureTimeNanos, "recordingStartCaptureTimeNanos");
    }

    /** The barrier due after the last written packet, if any; none once the recording has ended. */
    Optional<BarrierCheckpointRequest> due(long lastElapsedNanos, long lastServerTick) {
        if (end.get().isPresent()) {
            return Optional.empty();
        }
        return scheduler.dueForElapsed(lastElapsedNanos, lastServerTick);
    }

    /**
     * Captures and writes the first barrier. The recording starts at its
     * closing point.
     *
     * @return the frames written to the checkpoints
     */
    List<RawPacketFrame> writeFirst(Window window) throws IOException {
        BarrierCheckpointResult capture = awaitCapture(scheduler.first());
        window.skipThrough(capture.opening());
        List<TrackSet.Folded> folded = window.foldThrough(capture.opening(), capture.closing(), false);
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
    List<RawPacketFrame> write(BarrierCheckpointRequest request, Window window)
            throws IOException {
        BarrierCheckpointResult capture = awaitCapture(request);
        long elapsedNanos;
        try {
            elapsedNanos = Math.subtractExact(
                    capture.closing().captureTimeNanos(), recordingStartCaptureTimeNanos.getAsLong());
        } catch (ArithmeticException overflow) {
            throw new CorruptWriterException(
                    new IllegalArgumentException("checkpoint capture time cannot be rebased", overflow));
        }
        window.streamThrough(capture.opening());
        List<TrackSet.Folded> folded = window.foldThrough(capture.opening(), capture.closing(), true);
        return writeBarrier(capture, elapsedNanos, folded);
    }

    private List<RawPacketFrame> writeBarrier(
            BarrierCheckpointResult capture, long elapsedNanos, List<TrackSet.Folded> folded)
            throws IOException {
        int ordinal = scheduler.nextOrdinal();
        long serverTick = capture.closing().serverTick();
        List<RawPacketFrame> written = tracks.writeBarrier(
                new BarrierTimeline.Barrier(ordinal, elapsedNanos), capture.contributions(), folded);
        try {
            scheduler.markWritten(ordinal, elapsedNanos, serverTick);
        } catch (IllegalArgumentException invariantFailure) {
            throw new CorruptWriterException(invariantFailure);
        }
        return written;
    }

    private static void requireWindow(BarrierCheckpointResult capture) {
        if (capture == null) {
            throw new CorruptWriterException(
                    new IllegalArgumentException("checkpoint encoder returned null capture"));
        }
        if (capture.closing().compareTo(capture.opening()) < 0) {
            throw new CorruptWriterException(
                    new IllegalArgumentException("checkpoint window closes before it opens"));
        }
    }

    /**
     * Waits for the adapter's capture, which needs the server thread over
     * several ticks. What the recording captures meanwhile waits in the session
     * queue, whose byte limit ends the recording if the window is too long for
     * it. The wait ends with the recording, whatever becomes of the capture then,
     * or after {@link #CAPTURE_TIMEOUT}.
     *
     * @throws Abandoned when the recording ended before the window closed
     */
    private BarrierCheckpointResult awaitCapture(BarrierCheckpointRequest request) {
        CompletableFuture<BarrierCheckpointResult> capture =
                scheduler.capture(request).toCompletableFuture();
        long deadline = System.nanoTime() + CAPTURE_TIMEOUT.toNanos();
        try {
            while (true) {
                try {
                    BarrierCheckpointResult result = capture.get(POLL.toMillis(), TimeUnit.MILLISECONDS);
                    requireWindow(result);
                    OptionalLong ended = end.get();
                    if (ended.isPresent() && result.closing().captureTimeNanos() > ended.getAsLong()) {
                        throw new Abandoned();
                    }
                    return result;
                } catch (TimeoutException pending) {
                    if (end.get().isPresent()) {
                        throw new Abandoned();
                    }
                    if (System.nanoTime() - deadline > 0L) {
                        throw new AdapterCheckpointException(pending);
                    }
                }
            }
        } catch (ExecutionException | CancellationException | CompletionException exception) {
            if (end.get().isPresent()) {
                throw new Abandoned();
            }
            throw new AdapterCheckpointException(WriterFailures.unwrap(exception));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AdapterCheckpointException(interrupted);
        }
    }

    /** The recording ended before the window of a requested barrier closed; the barrier is left out. */
    static final class Abandoned extends RuntimeException {
        private Abandoned() {
            super("checkpoint abandoned: the recording has ended", null, false, false);
        }
    }

    /**
     * The stream a barrier's window lies in. Packets the recording captured
     * wait in the session queue until the window's points are known.
     */
    interface Window {
        /** Leaves out the packets captured up to the point, which precede the recording. */
        void skipThrough(CapturePoint point);

        /** Writes the packets captured up to the point to the stream. */
        void streamThrough(CapturePoint point) throws IOException;

        /**
         * Takes the packets captured up to the closing point as the frames of
         * the window, per track, and writes them to the stream when asked to.
         * In the window their time counts from its opening point.
         */
        List<TrackSet.Folded> foldThrough(CapturePoint opening, CapturePoint closing, boolean stream)
                throws IOException;

        /** Makes the point in time the recording's start, which rebases every later frame. */
        void start(long captureTimeNanos);
    }
}
