package dev.voldechse.replayframework.core.recording;

import dev.voldechse.replayframework.adapter.CheckpointEncoder;
import dev.voldechse.replayframework.core.recording.WriterFailures.AdapterCheckpointException;
import dev.voldechse.replayframework.core.recording.WriterFailures.CorruptWriterException;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpoint;
import java.io.IOException;
import java.util.ArrayList;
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

/**
 * Writes the checkpoint barriers of a recording: the initial one, and each
 * one the scheduler asks for. A requested barrier is captured by the
 * adapter, checked against its capture point and written to every track
 * once the packets before that point are written.
 *
 * <p>Owned by the appender's writer thread.</p>
 */
final class CheckpointBarrierWriter {
    private final CheckpointScheduler scheduler;
    private final TrackSet tracks;
    private static final java.time.Duration CAPTURE_TIMEOUT = java.time.Duration.ofSeconds(30);
    private static final java.time.Duration POLL = java.time.Duration.ofMillis(100);
    /** How long a capture may still finish after the recording was told to stop. */
    private static final java.time.Duration STOP_GRACE = java.time.Duration.ofSeconds(2);
    private final long recordingStartCaptureTimeNanos;
    private final BooleanSupplier stopRequested;

    CheckpointBarrierWriter(
            CheckpointScheduler scheduler,
            TrackSet tracks,
            long recordingStartCaptureTimeNanos,
            BooleanSupplier stopRequested) {
        this.stopRequested = Objects.requireNonNull(stopRequested, "stopRequested");
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.tracks = Objects.requireNonNull(tracks, "tracks");
        this.recordingStartCaptureTimeNanos = recordingStartCaptureTimeNanos;
    }

    /** Writes the barrier of the checkpoint taken when the recording started. */
    void writeInitial(ReplayCheckpoint initial) throws IOException {
        scheduler.registerInitial(initial);
        tracks.writeBarrier(initial, List.of(), List.of());
    }

    /** The barrier due after the last written packet, if any. */
    Optional<CheckpointEncoder.CheckpointRequest> due(long lastElapsedNanos, long lastServerTick) {
        return scheduler.dueForElapsed(lastElapsedNanos, lastServerTick);
    }

    /**
     * Captures and writes a requested barrier.
     *
     * @param request the barrier the scheduler asked for
     * @param drain writes the packets captured before the barrier's capture point
     * @return the written checkpoint
     */
    ReplayCheckpoint write(CheckpointEncoder.CheckpointRequest request, PacketDrain drain)
            throws IOException {
        CheckpointEncoder.CheckpointCapture capture = awaitCapture(request);
        if (capture == null) {
            throw new CorruptWriterException(
                    new IllegalArgumentException("checkpoint encoder returned null capture"));
        }
        long captureElapsedNanos;
        try {
            captureElapsedNanos = Math.subtractExact(
                    capture.point().captureTimeNanos(), recordingStartCaptureTimeNanos);
        } catch (ArithmeticException overflow) {
            throw new CorruptWriterException(
                    new IllegalArgumentException("checkpoint capture time cannot be rebased", overflow));
        }
        if (captureElapsedNanos < request.elapsedNanos()) {
            throw new CorruptWriterException(
                    new IllegalArgumentException("checkpoint capture precedes its request"));
        }
        drain.through(capture.point());
        List<RawPacketFrame> barrierFrames = new ArrayList<>(capture.initializationFrames());
        capture.subjects().forEach(state -> barrierFrames.addAll(state.frames()));
        capture.blockStates().forEach(blocks -> barrierFrames.addAll(blocks.frames()));
        for (RawPacketFrame frame : barrierFrames) {
            if (frame.elapsedNanos() != captureElapsedNanos
                    || frame.serverTick() != capture.point().serverTick()) {
                throw new CorruptWriterException(
                        new IllegalArgumentException(
                                "checkpoint frame does not match its actual capture point"));
            }
        }
        int ordinal = scheduler.nextOrdinal();
        ReplayCheckpoint canonical;
        try {
            canonical = new ReplayCheckpoint(
                    ordinal, captureElapsedNanos, capture.initializationFrames());
        } catch (IllegalArgumentException formatFailure) {
            throw new CorruptWriterException(formatFailure);
        }
        tracks.writeBarrier(canonical, capture.subjects(), capture.blockStates());
        try {
            scheduler.markWritten(canonical, capture.point().serverTick());
        } catch (IllegalArgumentException invariantFailure) {
            throw new CorruptWriterException(invariantFailure);
        }
        return canonical;
    }

    /**
     * Waits for the adapter's capture, which needs the server thread. The wait ends when the
     * recording was stopped meanwhile and a grace period passed (a server that shuts down blocks that thread, so the
     * capture would never finish) or after {@link #CAPTURE_TIMEOUT}.
     *
     * @throws Abandoned when the recording was stopped before the capture finished
     */
    private CheckpointEncoder.CheckpointCapture awaitCapture(CheckpointEncoder.CheckpointRequest request) {
        CompletableFuture<CheckpointEncoder.CheckpointCapture> capture = scheduler.capture(request).toCompletableFuture();
        long deadline = System.nanoTime() + CAPTURE_TIMEOUT.toNanos();
        long stoppedAt = 0L;
        try {
            while (true) {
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

    /** Writes the queued packets captured before a barrier's capture point. */
    @FunctionalInterface
    interface PacketDrain {
        void through(CheckpointEncoder.CapturePoint point) throws IOException;
    }
}
