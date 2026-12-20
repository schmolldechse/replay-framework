package dev.voldechse.replayframework.core.recording;

import dev.voldechse.replayframework.adapter.BarrierCheckpointRequest;
import dev.voldechse.replayframework.adapter.CaptureBridge;
import dev.voldechse.replayframework.adapter.CheckpointEncoder;
import dev.voldechse.replayframework.adapter.CaptureTarget;
import dev.voldechse.replayframework.api.recording.ReplayBudget;
import dev.voldechse.replayframework.api.recording.ReplayCompletionReason;
import dev.voldechse.replayframework.api.failure.ReplayFailureCode;
import dev.voldechse.replayframework.core.recording.WriterFailures.CorruptWriterException;
import dev.voldechse.replayframework.core.recording.WriterFailures.StorageWriteException;
import dev.voldechse.replayframework.format.RawPacketFrame;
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
 * segments, tracks the budget and seals the tracks; the tracks live in a
 * {@link TrackSet} and the checkpoint barriers are written by a
 * {@link CheckpointBarrierWriter}.
 *
 * <p>The loop must run on the session's virtual thread. No capture producer
 * may call a format writer or mutate the artifact lists.</p>
 */
final class RecordingSegmentAppender implements AutoCloseable {
    private final Path workspace;
    private volatile long recordingStartCaptureTimeNanos;
    private final SessionPacketQueue queue;
    private final RecordingBudgetTracker budgetTracker;
    private final TrackSet tracks;
    private final CheckpointBarrierWriter barriers;
    private final Consumer<ReplayCompletionReason> budgetStop;
    private final BiConsumer<ReplayFailureCode, Throwable> failure;
    private final Consumer<RecordingArtifacts> completion;
    private final java.util.concurrent.CompletionStage<Void> watchReady;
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
    private CaptureBridge.CapturePacket deferredPacket;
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
            LongConsumer started,
            Optional<RecordingDiagnosticsCollector> diagnostics) {
        this(workspace, adapterId, recordingStartCaptureTimeNanos, queue, budget, checkpointScheduler,
                budgetStop, failure, completion, dimensions, started,
                java.util.concurrent.CompletableFuture.completedFuture(null), diagnostics);
    }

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
            LongConsumer started,
            java.util.concurrent.CompletionStage<Void> watchReady,
            Optional<RecordingDiagnosticsCollector> diagnostics) {
        this.started = Objects.requireNonNull(started, "started");
        this.watchReady = Objects.requireNonNull(watchReady, "watchReady");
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
                () -> queue.closing() || budgetTracker.stopRequested());
        this.budgetStop = Objects.requireNonNull(budgetStop, "budgetStop");
        this.failure = Objects.requireNonNull(failure, "failure");
        this.completion = Objects.requireNonNull(completion, "completion");
    }

    /** Starts this appender on exactly one virtual thread. */
    Thread startWriter() {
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
                Optional<CaptureBridge.CapturePacket> next;
                if (deferredPacket != null) {
                    next = Optional.of(deferredPacket);
                    deferredPacket = null;
                } else {
                    next = queue.awaitNext();
                }
                if (next.isEmpty()) {
                    break;
                }
                processPacket(next.orElseThrow());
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
        // Wait until the watch observed its first tick, so the first
        // checkpoint plans the subjects the watch actually keeps.
        awaitWatchReady();
        // The global track always exists, so every recording has track 0.
        tracks.track(new TrackDraft.Global());
        try {
            countCheckpointFrames(barriers.writeFirst(window));
        } catch (CheckpointBarrierWriter.Abandoned abandoned) {
            throw new IllegalStateException("the recording ended before its first checkpoint", abandoned);
        }
        started.accept(recordingStartCaptureTimeNanos);
    }

    private void awaitWatchReady() {
        watchReady.toCompletableFuture().join();
    }

    private void processPacket(CaptureBridge.CapturePacket captured) throws IOException {
        if (predatesRecording(captured)) {
            return;
        }
        appendPacket(captured);
        if (captured.context().isPresence()) {
            // No frame was written, so no time has passed for the checkpoint schedule.
            return;
        }

        Optional<BarrierCheckpointRequest> periodic =
                barriers.due(lastElapsedNanos, lastServerTick);
        periodic.ifPresent(this::writeCheckpointUnchecked);
    }

    /** Appends one ordered delta without recursively scheduling a checkpoint. */
    private void appendPacket(CaptureBridge.CapturePacket captured) throws IOException {
        if (predatesRecording(captured)) {
            return;
        }
        if (captured.context().target() instanceof CaptureTarget.SubjectPresence presence) {
            tracks.presence(TrackKeys.subject(presence.subject()), presence.present(), elapsedNanos(captured));
            return;
        }
        RawPacketFrame frame = toFrame(captured);
        validateOrder(frame);
        TrackWriter track = tracks.track(TrackKeys.draft(captured.context(), frame.world()));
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
            // The recording ends without this barrier; its packets stay in the queue.
            barriers.abandon();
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
        public void skipThrough(CheckpointEncoder.CapturePoint point) {
            while (nextThrough(point).isPresent()) {
                // left out
            }
        }

        @Override
        public void streamThrough(CheckpointEncoder.CapturePoint point) throws IOException {
            Optional<CaptureBridge.CapturePacket> next;
            while ((next = nextThrough(point)).isPresent()) {
                appendPacket(next.orElseThrow());
            }
        }

        @Override
        public List<TrackSet.Folded> foldThrough(CheckpointEncoder.CapturePoint point, boolean stream)
                throws IOException {
            Map<TrackKey, List<RawPacketFrame>> frames = new LinkedHashMap<>();
            Map<TrackKey, TrackDraft> byKey = new LinkedHashMap<>();
            Optional<CaptureBridge.CapturePacket> next;
            while ((next = nextThrough(point)).isPresent()) {
                CaptureBridge.CapturePacket packet = next.orElseThrow();
                if (predatesRecording(packet)) {
                    continue;
                }
                if (packet.context().target() instanceof CaptureTarget.SubjectPresence presence) {
                    if (stream) {
                        appendPacket(packet);
                    } else {
                        // The first barrier is the start of the recording: whatever
                        // happened to a subject before it is in the barrier's subjects.
                        tracks.presence(TrackKeys.subject(presence.subject()), presence.present(), 0L);
                    }
                    continue;
                }
                RawPacketFrame frame = toFrame(packet);
                TrackDraft draft = TrackKeys.draft(packet.context(), frame.world());
                byKey.putIfAbsent(draft.key(), draft);
                frames.computeIfAbsent(draft.key(), ignored -> new ArrayList<>()).add(frame);
                if (stream) {
                    appendPacket(packet);
                }
            }
            List<TrackSet.Folded> folded = new ArrayList<>(frames.size());
            frames.forEach((key, list) -> folded.add(new TrackSet.Folded(byKey.get(key), list)));
            return folded;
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
    private Optional<CaptureBridge.CapturePacket> nextThrough(CheckpointEncoder.CapturePoint point) {
        CaptureBridge.CapturePacket packet = deferredPacket;
        if (packet == null) {
            Optional<CaptureBridge.CapturePacket> polled = queue.pollNext();
            if (polled.isEmpty()) {
                return Optional.empty();
            }
            packet = polled.orElseThrow();
        }
        if (isAfter(packet, point)) {
            deferredPacket = packet;
            return Optional.empty();
        }
        deferredPacket = null;
        return Optional.of(packet);
    }

    private static boolean isAfter(
            CaptureBridge.CapturePacket packet,
            CheckpointEncoder.CapturePoint point) {
        return packet.captureTimeNanos() > point.captureTimeNanos()
                || (packet.captureTimeNanos() == point.captureTimeNanos()
                && packet.serverTick() > point.serverTick())
                || (packet.captureTimeNanos() == point.captureTimeNanos()
                && packet.serverTick() == point.serverTick()
                && packet.sequence() > point.sequence());
    }

    /**
     * A packet captured before the recording became active but queued after.
     * The recording starts at its start time, so it has no place for it.
     */
    private boolean predatesRecording(CaptureBridge.CapturePacket captured) {
        return captured.captureTimeNanos() < recordingStartCaptureTimeNanos;
    }

    private long elapsedNanos(CaptureBridge.CapturePacket captured) {
        long elapsedNanos;
        try {
            elapsedNanos = Math.subtractExact(
                    captured.captureTimeNanos(), recordingStartCaptureTimeNanos);
        } catch (ArithmeticException overflow) {
            throw new IllegalArgumentException("capture time cannot be rebased", overflow);
        }
        if (elapsedNanos < 0L) {
            throw new IllegalArgumentException("capture time precedes recording start");
        }
        return elapsedNanos;
    }

    private RawPacketFrame toFrame(CaptureBridge.CapturePacket captured) {
        long elapsedNanos = elapsedNanos(captured);
        return new RawPacketFrame(
                elapsedNanos,
                captured.serverTick(),
                captured.sequence(),
                captured.phase(),
                captured.packetId(),
                captured.payload(),
                TrackKeys.frameWorld(captured.context()));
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
                // Completion is a notification after the artifact snapshot;
                // it cannot reopen or invalidate already sealed files.
            }
        }
    }

    private RecordingArtifacts snapshotArtifacts(
            Optional<ReplayCompletionReason> reason, Optional<Path> diagnosticsFile) {
        RecordingBudgetTracker.BudgetSnapshot snapshot = budgetTracker.snapshot();
        return new RecordingArtifacts(
                workspace,
                tracks.artifacts(),
                snapshot.lastElapsedNanos(),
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
        /** Constructor state; no writer thread owns the session yet. */
        NEW,
        /** The virtual writer owns all artifact mutations and drains the queue. */
        RUNNING,
        /** Local files are sealed; this is not yet an AVAILABLE publication. */
        SEALED,
        /** A technical failure prevents a clean finalization handoff. */
        FAILED
    }

    /**
     * The sealed artifacts of a recording.
     *
     * @param workspace the recording workspace; every track's files are below it
     * @param tracks the tracks in order of their IDs
     * @param durationNanos replay duration
     * @param barriers the shared checkpoint barrier timeline
     * @param payloadBytes recorded payload bytes
     * @param packetCount recorded packets
     * @param segmentCount segments over all tracks
     * @param checkpointCount checkpoint barriers; every track has one checkpoint per barrier
     * @param completionReason why the recording ended, when a budget ended it
     * @param diagnosticsFile {@code diagnostics.json} in the workspace, when it was written
     */
    record RecordingArtifacts(
            Path workspace,
            List<TrackWriter.TrackArtifacts> tracks,
            long durationNanos,
            dev.voldechse.replayframework.format.index.BarrierTimeline barriers,
            long payloadBytes,
            long packetCount,
            long segmentCount,
            long checkpointCount,
            Optional<ReplayCompletionReason> completionReason,
            Optional<Path> diagnosticsFile) {
        RecordingArtifacts {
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
