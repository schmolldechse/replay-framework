package dev.voldechse.replayframework.core.recording.writer;

import dev.voldechse.replayframework.adapter.capture.CaptureEvent;
import dev.voldechse.replayframework.adapter.capture.CapturePoint;
import dev.voldechse.replayframework.adapter.capture.CapturedPacket;
import dev.voldechse.replayframework.adapter.capture.SubjectPresence;
import dev.voldechse.replayframework.adapter.capture.TrackTarget;
import dev.voldechse.replayframework.adapter.checkpoint.BarrierCheckpointRequest;
import dev.voldechse.replayframework.api.failure.ReplayFailureCode;
import dev.voldechse.replayframework.api.recording.ReplayBudget;
import dev.voldechse.replayframework.api.recording.ReplayCompletionReason;
import dev.voldechse.replayframework.core.recording.track.TrackSet;
import dev.voldechse.replayframework.core.recording.track.TrackWriter;
import dev.voldechse.replayframework.core.recording.track.WorldDimensions;
import dev.voldechse.replayframework.core.recording.track.WriterFailures;
import dev.voldechse.replayframework.core.recording.track.WriterFailures.CorruptWriterException;
import dev.voldechse.replayframework.core.recording.track.WriterFailures.StorageWriteException;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import dev.voldechse.replayframework.format.track.TrackKey;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.LongConsumer;

/**
 * Single-owner writer for the immutable artifacts of one recording session.
 * It drains the session queue, routes each packet to its track, rotates
 * segments, tracks the budget and seals the tracks. The tracks live in a
 * {@link TrackSet} and the checkpoint barriers are written by a
 * {@link CheckpointBarrierWriter}.
 *
 * <p>The loop must run on the session's virtual thread. No capture producer
 * may call a format writer or mutate the artifact lists.</p>
 */
public final class RecordingSegmentAppender implements AutoCloseable {
    private final Path workspace;
    private volatile long recordingStartCaptureTimeNanos;
    private final SessionPacketQueue queue;
    private final RecordingBudgetTracker budgetTracker;
    private final TrackSet tracks;
    private final CheckpointBarrierWriter barriers;
    private final Consumer<ReplayCompletionReason> budgetStop;
    private final BiConsumer<ReplayFailureCode, Throwable> failure;
    private final Consumer<RecordingArtifacts> completion;
    private final Optional<RecordingDiagnosticsCollector> diagnostics;
    private final AtomicBoolean loopStarted = new AtomicBoolean();
    private final AtomicBoolean failureReported = new AtomicBoolean();
    private final AtomicBoolean completionReported = new AtomicBoolean();

    private State state = State.NEW;
    private long segmentCount;
    private long lastElapsedNanos = -1L;
    private long lastServerTick = -1L;
    private int lastSequence = -1;
    /** The first packet after a checkpoint point, taken from the queue to find the point. */
    private CaptureEvent deferredPacket;
    private final LongConsumer started;
    private boolean budgetStopNotified;
    private RecordingArtifacts sealedArtifacts;

    RecordingSegmentAppender(
            Path workspace,
            String adapterId,
            long recordingStartCaptureTimeNanos,
            SessionPacketQueue queue,
            ReplayBudget budget,
            CheckpointScheduler checkpointScheduler,
            Consumer<ReplayCompletionReason> budgetStop,
            BiConsumer<ReplayFailureCode, Throwable> failure,
            Consumer<RecordingArtifacts> completion,
            WorldDimensions dimensions,
            LongConsumer started) {
        this(workspace, adapterId, recordingStartCaptureTimeNanos, queue, budget,
                checkpointScheduler, budgetStop, failure, completion, dimensions, started, Optional.empty());
    }

    public RecordingSegmentAppender(
            Path workspace,
            String adapterId,
            long recordingStartCaptureTimeNanos,
            SessionPacketQueue queue,
            ReplayBudget budget,
            CheckpointScheduler checkpointScheduler,
            Consumer<ReplayCompletionReason> budgetStop,
            BiConsumer<ReplayFailureCode, Throwable> failure,
            Consumer<RecordingArtifacts> completion,
            WorldDimensions dimensions,
            LongConsumer started,
            Optional<RecordingDiagnosticsCollector> diagnostics) {
        this.started = Objects.requireNonNull(started, "started");
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
        this.workspace = requireWorkspace(workspace);
        this.recordingStartCaptureTimeNanos = recordingStartCaptureTimeNanos;
        this.queue = Objects.requireNonNull(queue, "queue");
        this.budgetTracker = new RecordingBudgetTracker(Objects.requireNonNull(budget, "budget"));
        this.tracks = new TrackSet(this.workspace, requireAdapterId(adapterId), budget, dimensions);
        this.barriers = new CheckpointBarrierWriter(
                Objects.requireNonNull(checkpointScheduler, "checkpointScheduler"),
                tracks,
                () -> this.recordingStartCaptureTimeNanos,
                queue::end);
        this.budgetStop = Objects.requireNonNull(budgetStop, "budgetStop");
        this.failure = Objects.requireNonNull(failure, "failure");
        this.completion = Objects.requireNonNull(completion, "completion");
    }

    /** Starts this appender on exactly one virtual thread. */
    public Thread startWriter() {
        if (!loopStarted.compareAndSet(false, true)) {
            throw new IllegalStateException("recording appender was already started");
        }
        return Thread.startVirtualThread(this::runWriterLoopInternal);
    }

    /** Drains and writes the session queue on the calling writer thread. */
    void runWriterLoop() {
        if (!loopStarted.compareAndSet(false, true)) {
            throw new IllegalStateException("recording appender was already started");
        }
        runWriterLoopInternal();
    }

    private void runWriterLoopInternal() {
        state = State.RUNNING;
        try {
            initializeArtifacts();
            while (true) {
                Optional<CaptureEvent> next;
                if (deferredPacket != null) {
                    next = Optional.of(deferredPacket);
                    deferredPacket = null;
                } else {
                    next = queue.awaitNext();
                }
                if (next.isEmpty()) {
                    break;
                }
                process(next.orElseThrow());
            }
            seal();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            fail(ReplayFailureCode.SERVER_CRASH, interrupted);
        } catch (Throwable unexpected) {
            fail(WriterFailures.classify(unexpected), WriterFailures.unwrap(unexpected));
        }
    }

    /** Returns immutable artifacts after {@link #runWriterLoop()} sealed them. */
    RecordingArtifacts finishForFinalization() {
        if (state != State.SEALED || sealedArtifacts == null) {
            throw new IllegalStateException("recording appender is not sealed: " + state);
        }
        return sealedArtifacts;
    }

    /** Aborts the open writer and reports one classified failure. */
    void abort(Throwable cause) {
        Objects.requireNonNull(cause, "cause");
        fail(ReplayFailureCode.INTERNAL_ERROR, cause);
    }

    @Override
    public void close() {
        if (state == State.NEW || state == State.RUNNING) {
            abort(new IllegalStateException("recording appender closed before sealing"));
        }
    }

    private void initializeArtifacts() throws IOException {
        // The global track always exists, so every recording has track 0.
        tracks.track(new TrackTarget.Global());
        try {
            countCheckpointFrames(barriers.writeFirst(window));
        } catch (CheckpointBarrierWriter.Abandoned abandoned) {
            throw new IllegalStateException("the recording ended before its first checkpoint", abandoned);
        }
        started.accept(recordingStartCaptureTimeNanos);
    }

    private void process(CaptureEvent event) throws IOException {
        if (predatesRecording(event)) {
            return;
        }
        append(event);
        if (event instanceof CapturedPacket) {
            // Only a frame moves the time the checkpoint schedule follows.
            barriers.due(lastElapsedNanos, lastServerTick).ifPresent(this::writeCheckpointUnchecked);
        }
    }

    /** Appends one event to its track without scheduling a checkpoint. */
    private void append(CaptureEvent event) throws IOException {
        if (predatesRecording(event)) {
            return;
        }
        switch (event) {
            case SubjectPresence presence ->
                    tracks.presence(presence.target(), presence.present(), elapsedNanos(presence));
            case CapturedPacket packet -> append(packet);
        }
    }

    private void append(CapturedPacket packet) throws IOException {
        RawPacketFrame frame = toFrame(packet, elapsedNanos(packet));
        validateOrder(frame);
        TrackWriter track = tracks.track(packet.target());
        boolean rotate;
        try {
            rotate = track.segmentDurationReached(frame.elapsedNanos());
        } catch (ArithmeticException overflow) {
            throw new CorruptWriterException(
                    new IllegalArgumentException("segment duration calculation overflow", overflow));
        }
        if (rotate && !budgetTracker.stopRequested()) {
            TrackSet.finishSegment(track);
        }

        // A structural rotation may have sealed the previous segment before a
        // budget callback became visible. Already accepted queue entries still
        // need a complete artifact, even if that creates the documented
        // frame-accurate overhang beyond the configured session budget.
        boolean opened;
        try {
            opened = track.append(frame);
        } catch (IOException exception) {
            throw new StorageWriteException(exception);
        } catch (IllegalArgumentException formatFailure) {
            throw new CorruptWriterException(formatFailure);
        }
        if (diagnostics.isPresent()) {
            diagnostics.get().frame(track.spec(), frame, opened);
        }
        if (opened) {
            segmentCount++;
            notifyBudgetStop(budgetTracker.afterSegmentOpened(segmentCount).completionReason());
        }
        lastElapsedNanos = frame.elapsedNanos();
        lastServerTick = frame.serverTick();
        lastSequence = frame.sequence();
        RecordingBudgetTracker.BudgetObservation observation = budgetTracker.afterFrame(
                frame, RecordingBudgetTracker.UnitKind.DELTA_FRAME);
        notifyBudgetStop(observation.completionReason());

        if (track.segmentSizeReached() && !budgetTracker.stopRequested()) {
            TrackSet.finishSegment(track);
        }
    }

    private void writeCheckpointUnchecked(BarrierCheckpointRequest request) {
        try {
            countCheckpointFrames(barriers.write(request, window));
        } catch (CheckpointBarrierWriter.Abandoned abandoned) {
            // The recording ends without this barrier. Its packets stay in the queue.
        } catch (IOException exception) {
            throw new StorageWriteException(exception);
        }
    }

    private void countCheckpointFrames(List<RawPacketFrame> frames) {
        for (RawPacketFrame frame : frames) {
            RecordingBudgetTracker.BudgetObservation observation = budgetTracker.afterFrame(
                    frame, RecordingBudgetTracker.UnitKind.CHECKPOINT_FRAME);
            notifyBudgetStop(observation.completionReason());
        }
    }

    /**
     * The stream a checkpoint barrier's window lies in. The Paper adapters
     * publish all packets before a point before they allocate the point, so
     * once the point is known, everything up to it is in the queue. While a
     * capture is awaited, packets stay in the queue and count against its limit.
     */
    private final CheckpointBarrierWriter.Window window = new CheckpointBarrierWriter.Window() {
        @Override
        public void skipThrough(CapturePoint point) {
            while (nextThrough(point).isPresent()) {
                // left out
            }
        }

        @Override
        public void streamThrough(CapturePoint point) throws IOException {
            Optional<CaptureEvent> next;
            while ((next = nextThrough(point)).isPresent()) {
                append(next.orElseThrow());
            }
        }

        @Override
        public List<TrackSet.Folded> foldThrough(CapturePoint opening, CapturePoint closing, boolean stream)
                throws IOException {
            Map<TrackKey, TrackSet.Folded> folded = new LinkedHashMap<>();
            Optional<CaptureEvent> next;
            while ((next = nextThrough(closing)).isPresent()) {
                CaptureEvent event = next.orElseThrow();
                if (predatesRecording(event)) {
                    continue;
                }
                if (event instanceof CapturedPacket packet) {
                    folded.computeIfAbsent(packet.target().key(),
                                    _ -> new TrackSet.Folded(packet.target(), new ArrayList<>()))
                            .frames().add(toFrame(
                                    packet, packet.at().captureTimeNanos() - opening.captureTimeNanos()));
                }
                if (stream) {
                    append(event);
                } else if (event instanceof SubjectPresence presence) {
                    // The first barrier is the start of the recording. Earlier changes of a subject
                    // are part of the subjects of the barrier.
                    tracks.presence(presence.target(), presence.present(), 0L);
                }
            }
            return List.copyOf(folded.values());
        }

        @Override
        public void start(long captureTimeNanos) {
            recordingStartCaptureTimeNanos = captureTimeNanos;
        }
    };

    /**
     * The next packet captured up to the point. The first packet after it is
     * kept for the writer loop. Everything not taken stays in the queue, where
     * it counts against the queue's byte limit.
     */
    private Optional<CaptureEvent> nextThrough(CapturePoint point) {
        CaptureEvent packet = deferredPacket;
        if (packet == null) {
            Optional<CaptureEvent> polled = queue.pollNext();
            if (polled.isEmpty()) {
                return Optional.empty();
            }
            packet = polled.orElseThrow();
        }
        if (packet.at().compareTo(point) > 0) {
            deferredPacket = packet;
            return Optional.empty();
        }
        deferredPacket = null;
        return Optional.of(packet);
    }

    /**
     * A packet captured before the recording became active but queued after.
     * The recording starts at its start time, so it has no place for it.
     */
    private boolean predatesRecording(CaptureEvent captured) {
        return captured.at().captureTimeNanos() < recordingStartCaptureTimeNanos;
    }

    private long elapsedNanos(CaptureEvent captured) {
        long elapsedNanos;
        try {
            elapsedNanos = Math.subtractExact(
                    captured.at().captureTimeNanos(), recordingStartCaptureTimeNanos);
        } catch (ArithmeticException overflow) {
            throw new IllegalArgumentException("capture time cannot be rebased", overflow);
        }
        if (elapsedNanos < 0L) {
            throw new IllegalArgumentException("capture time precedes recording start");
        }
        return elapsedNanos;
    }

    private static RawPacketFrame toFrame(CapturedPacket packet, long elapsedNanos) {
        return new RawPacketFrame(
                elapsedNanos, packet.at().serverTick(), packet.at().sequence(), packet.packetId(), packet.payload());
    }

    private void validateOrder(RawPacketFrame frame) {
        if (lastElapsedNanos < 0L) {
            return;
        }
        boolean beforeLast = frame.elapsedNanos() < lastElapsedNanos
                || (frame.elapsedNanos() == lastElapsedNanos
                && frame.serverTick() < lastServerTick)
                || (frame.elapsedNanos() == lastElapsedNanos
                && frame.serverTick() == lastServerTick
                && frame.sequence() < lastSequence);
        if (beforeLast) {
            throw new IllegalArgumentException("captured frames moved backwards");
        }
    }

    private void seal() throws IOException {
        if (state != State.RUNNING) {
            return;
        }
        tracks.finishAll();
        Optional<Path> diagnosticsFile = diagnostics.flatMap(
                collector -> collector.write(workspace, tracks.artifacts()));
        state = State.SEALED;
        sealedArtifacts = snapshotArtifacts(budgetTracker.completionReason(), diagnosticsFile);
        if (completionReported.compareAndSet(false, true)) {
            try {
                completion.accept(sealedArtifacts);
            } catch (Throwable ignored) {
                // Completion is a notification after the artifact snapshot.
                // It cannot reopen or invalidate already sealed files.
            }
        }
    }

    private RecordingArtifacts snapshotArtifacts(
            Optional<ReplayCompletionReason> reason, Optional<Path> diagnosticsFile) {
        RecordingBudgetTracker.BudgetSnapshot snapshot = budgetTracker.snapshot();
        return new RecordingArtifacts(
                workspace,
                tracks.artifacts(),
                queue.end().orElseThrow() - recordingStartCaptureTimeNanos,
                tracks.barrierTimeline(),
                snapshot.payloadBytes(),
                snapshot.packetCount(),
                segmentCount,
                tracks.barrierCount(),
                reason,
                diagnosticsFile);
    }

    private void notifyBudgetStop(Optional<ReplayCompletionReason> reason) {
        if (reason.isEmpty() || budgetStopNotified) {
            return;
        }
        budgetStopNotified = true;
        try {
            budgetStop.accept(reason.orElseThrow());
        } catch (Throwable callbackFailure) {
            throw new IllegalStateException("budget stop callback failed", callbackFailure);
        }
    }

    private void fail(ReplayFailureCode code, Throwable cause) {
        if (state == State.SEALED || state == State.FAILED) {
            return;
        }
        state = State.FAILED;
        tracks.abortAll(cause);
        if (failureReported.compareAndSet(false, true)) {
            try {
                failure.accept(code, cause);
            } catch (Throwable ignored) {
                // A failure callback must never escape into the writer thread.
            }
        }
    }

    private static Path requireWorkspace(Path workspace) {
        Objects.requireNonNull(workspace, "workspace");
        Path normalized = workspace.toAbsolutePath().normalize();
        if (!Files.isDirectory(normalized, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalArgumentException("workspace must be a directory");
        }
        if (Files.isSymbolicLink(normalized)) {
            throw new SecurityException("workspace must not be a symbolic link");
        }
        try {
            return normalized.toRealPath();
        } catch (IOException failure) {
            throw new IllegalArgumentException("workspace cannot be canonicalized", failure);
        }
    }

    private static String requireAdapterId(String adapterId) {
        Objects.requireNonNull(adapterId, "adapterId");
        if (adapterId.isBlank() || adapterId.contains("/") || adapterId.contains("\\")) {
            throw new IllegalArgumentException("adapterId is not a stable path-independent value");
        }
        return adapterId;
    }

    private enum State {
        /** Used by the constructor. No writer thread owns the session yet. */
        NEW,
        /** The virtual writer owns all artifact mutations and drains the queue. */
        RUNNING,
        /** Local files are sealed. This is not yet an AVAILABLE publication. */
        SEALED,
        /** A technical failure prevents a clean finalization handoff. */
        FAILED
    }

    /**
     * The sealed artifacts of a recording.
     *
     * @param workspace the recording workspace, every track's files are below it
     * @param tracks the tracks in order of their IDs
     * @param durationNanos replay duration, from the first barrier to the end of the recording
     * @param barriers the shared checkpoint barrier timeline
     * @param payloadBytes recorded payload bytes
     * @param packetCount recorded packets
     * @param segmentCount segments over all tracks
     * @param checkpointCount checkpoint barriers, every track has one checkpoint per barrier
     * @param completionReason why the recording ended, when a budget ended it
     * @param diagnosticsFile {@code diagnostics.json} in the workspace, when it was written
     */
    public record RecordingArtifacts(
            Path workspace,
            List<TrackWriter.TrackArtifacts> tracks,
            long durationNanos,
            BarrierTimeline barriers,
            long payloadBytes,
            long packetCount,
            long segmentCount,
            long checkpointCount,
            Optional<ReplayCompletionReason> completionReason,
            Optional<Path> diagnosticsFile) {
        public RecordingArtifacts {
            Objects.requireNonNull(workspace, "workspace");
            Objects.requireNonNull(barriers, "barriers");
            Objects.requireNonNull(diagnosticsFile, "diagnosticsFile");
            tracks = List.copyOf(Objects.requireNonNull(tracks, "tracks"));
            completionReason = Objects.requireNonNull(completionReason, "completionReason");
            if (durationNanos < 0L || payloadBytes < 0L || packetCount < 0L
                    || segmentCount < 0L || checkpointCount < 0L) {
                throw new IllegalArgumentException("recording artifact counters must not be negative");
            }
        }
    }
}
