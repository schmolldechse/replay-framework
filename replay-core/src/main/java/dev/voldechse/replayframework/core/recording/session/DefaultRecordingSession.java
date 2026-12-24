package dev.voldechse.replayframework.core.recording.session;

import dev.voldechse.replayframework.adapter.capture.CaptureEvent;
import dev.voldechse.replayframework.api.event.ReplayEventPublisher;
import dev.voldechse.replayframework.api.failure.ReplayFailureCode;
import dev.voldechse.replayframework.api.id.RecordingSessionId;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.marker.Marker;
import dev.voldechse.replayframework.api.marker.MarkerKey;
import dev.voldechse.replayframework.api.marker.ReplayMarkers;
import dev.voldechse.replayframework.api.recording.MarkResult;
import dev.voldechse.replayframework.api.recording.RecordingRequest;
import dev.voldechse.replayframework.api.recording.RecordingSession;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.api.recording.ReplayCompletionReason;
import dev.voldechse.replayframework.core.capture.CaptureSink;
import dev.voldechse.replayframework.core.recording.writer.RecordingSegmentAppender;
import dev.voldechse.replayframework.core.recording.writer.SessionPacketQueue;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Internal session implementation shared by the public handle and one router
 * sink. All mutable state belongs to this session instance. Overlapping
 * sessions never share queue, status, metric or failure references.
 */
public final class DefaultRecordingSession implements RecordingSession, CaptureSink {
    private final RecordingSessionId id;
    private final ReplayId replayId;
    private final RecordingRequest request;
    private final ResolvedRecordingScope resolvedScope;
    private final SessionPacketQueue queue;
    private final RecordingCoordinator coordinator;
    private final AtomicReference<RecordingStatus> status =
            new AtomicReference<>(RecordingStatus.INITIALIZING);
    private final AtomicReference<ReplayFailureCode> failureCode = new AtomicReference<>();
    private final AtomicReference<String> failureDescription = new AtomicReference<>();
    private final AtomicReference<CompletableFuture<RecordingSession>> stopFuture =
            new AtomicReference<>();
    private final AtomicReference<RecordingSegmentAppender> appender =
            new AtomicReference<>();
    private final AtomicReference<RecordingSegmentAppender.RecordingArtifacts> sealedArtifacts =
            new AtomicReference<>();
    private final Object captureStateLock = new Object();
    private final AtomicReference<ReplayCompletionReason> requestedCompletionReason =
            new AtomicReference<>();
    private final AtomicLong totalBytes = new AtomicLong();
    private final AtomicLong packetCount = new AtomicLong();
    private final AtomicLong segmentCount = new AtomicLong();
    private final AtomicLong checkpointCount = new AtomicLong();
    private final AtomicLong recordingStartNanos = new AtomicLong();
    private final List<Marker> markers = new CopyOnWriteArrayList<>();
    private final CompletableFuture<Void> begun = new CompletableFuture<>();
    private final CompletableFuture<ReplayEventPublisher.RecordingCompleted> completion = new CompletableFuture<>();

    DefaultRecordingSession(
            RecordingSessionId id,
            ReplayId replayId,
            RecordingRequest request,
            ResolvedRecordingScope resolvedScope,
            SessionPacketQueue queue,
            RecordingCoordinator coordinator) {
        this.id = Objects.requireNonNull(id, "id");
        this.replayId = Objects.requireNonNull(replayId, "replayId");
        this.request = Objects.requireNonNull(request, "request");
        this.resolvedScope = Objects.requireNonNull(resolvedScope, "resolvedScope");
        this.queue = Objects.requireNonNull(queue, "queue");
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
    }

    @Override
    public RecordingSessionId id() {
        return id;
    }

    /** Internal alias used by CaptureRouter without exposing a new public API. */
    @Override
    public RecordingSessionId sessionId() {
        return id;
    }

    @Override
    public ReplayId replayId() {
        return replayId;
    }

    @Override
    public RecordingStatus status() {
        return status.get();
    }

    @Override
    public Metrics metrics() {
        long start = recordingStartNanos.get();
        long end = queue.end().orElseGet(System::nanoTime);
        return new Metrics(
                Duration.ofNanos(start == 0L ? 0L : Math.max(0L, end - start)),
                totalBytes.get(),
                packetCount.get(),
                segmentCount.get(),
                checkpointCount.get());
    }

    @Override
    public <T> MarkResult mark(MarkerKey<T> key, T value) {
        return keep(key, value, null);
    }

    @Override
    public <T> MarkResult mark(MarkerKey<T> key, T value, String style) {
        return keep(key, value, Objects.requireNonNull(style, "style"));
    }

    private <T> MarkResult keep(MarkerKey<T> key, T value, String style) {
        Objects.requireNonNull(key, "key");
        // Read before the status, so a marker that is kept lies before the end.
        Duration at = metrics().duration();
        if (status.get() != RecordingStatus.RECORDING) {
            return MarkResult.NOT_RECORDING;
        }
        Marker marker = Marker.of(at, key, value, style);
        if (marker.data().toString().length() > ReplayMarkers.MAX_DATA_LENGTH) {
            return MarkResult.TOO_LARGE;
        }
        synchronized (markers) {
            if (markers.size() >= ReplayMarkers.MAX_MARKERS) {
                return MarkResult.LIMIT_REACHED;
            }
            markers.add(marker);
        }
        coordinator.onMarked(this);
        return MarkResult.KEPT;
    }

    /** @return the markers set so far, in the order they were set */
    public List<Marker> markers() {
        return List.copyOf(markers);
    }

    @Override
    public Optional<ReplayFailureCode> failureCode() {
        return Optional.ofNullable(failureCode.get());
    }

    @Override
    public Optional<String> failureDescription() {
        return Optional.ofNullable(failureDescription.get());
    }

    @Override
    public CompletionStage<ReplayEventPublisher.RecordingCompleted> completion() {
        return completion.minimalCompletionStage();
    }

    /** Completes {@link #completion()} once, after the status became terminal. */
    private void terminated() {
        RecordingStatus current = status.get();
        boolean available = current == RecordingStatus.AVAILABLE;
        completion.complete(new ReplayEventPublisher.RecordingCompleted(
                id,
                replayId,
                current,
                available
                        ? Optional.of(requestedCompletionReason().orElse(ReplayCompletionReason.MANUAL))
                        : Optional.empty(),
                available ? Optional.empty() : failureCode(),
                Instant.now()));
    }

    @Override
    public CompletionStage<RecordingSession> stop() {
        CompletableFuture<RecordingSession> existing = stopFuture.get();
        if (existing != null) {
            return existing;
        }
        CompletableFuture<RecordingSession> created = new CompletableFuture<>();
        if (!stopFuture.compareAndSet(null, created)) {
            return stopFuture.get();
        }

        if (!status.compareAndSet(RecordingStatus.RECORDING, RecordingStatus.FINALIZING)) {
            created.complete(this);
            return created;
        }

        requestedCompletionReason.compareAndSet(null, ReplayCompletionReason.MANUAL);
        finish(ReplayCompletionReason.MANUAL);
        return created;
    }

    /** Lets the writer finish, after the status became FINALIZING. */
    private void finish(ReplayCompletionReason reason) {
        // Published before the writer can finish, and never before the recording has begun.
        begun.thenRun(() -> coordinator.publishEvent(new ReplayEventPublisher.RecordingStatusChanged(
                id, replayId, RecordingStatus.RECORDING, RecordingStatus.FINALIZING, Instant.now())));
        queue.closeForEnqueue();
        coordinator.unregister(id);
        coordinator.sessionUpdated(this);
        if (appender.get() == null) {
            coordinator.finalizeLater(this, reason);
        }
    }

    @Override
    public boolean accepts(CaptureEvent packet) {
        Objects.requireNonNull(packet, "packet");
        if (status.get() != RecordingStatus.RECORDING
                || queue.closed()
                || !ownsObservation(packet)) {
            return false;
        }
        if (!resolvedScope.accepts(packet)) {
            outOfScope.increment();
            return false;
        }
        // Last: only copies this recording accepts count as seen.
        return true;
    }

    /** Packets outside the recording's scope, for diagnostics. */
    long outOfScope() {
        return outOfScope.sum();
    }

    /** Recipient copies merged into one frame, for diagnostics. */
    private final java.util.concurrent.atomic.LongAdder outOfScope =
            new java.util.concurrent.atomic.LongAdder();

    /** Names the scene observation whose packets belong to this recording. */
    void observation(java.util.UUID observationId) {
        this.observationId = Objects.requireNonNull(observationId, "observationId");
    }

    /** A packet belongs to the recording whose watch delivered it, and to no other. */
    private boolean ownsObservation(CaptureEvent packet) {
        return packet.observation().equals(observationId);
    }

    private volatile java.util.UUID observationId;

    @Override
    public void enqueue(CaptureEvent packet) {
        Objects.requireNonNull(packet, "packet");
        if (status.get() != RecordingStatus.RECORDING) {
            throw new IllegalStateException("recording session does not accept packets: " + status.get());
        }
        queue.enqueue(packet);
        packetCount.incrementAndGet();
        totalBytes.addAndGet(packet.payloadBytes());
        coordinator.packetCaptured();
        coordinator.sessionUpdated(this);
    }

    /**
     * Lets this sink accept packets. The recording begins later, with its
     * first checkpoint. See {@link #begin}.
     */
    void activate() {
        if (!status.compareAndSet(RecordingStatus.INITIALIZING, RecordingStatus.RECORDING)) {
            throw new IllegalStateException("recording session cannot be activated from " + status.get());
        }
        recordingStartNanos.compareAndSet(0L, System.nanoTime());
        coordinator.sessionUpdated(this);
    }

    /** Installs the single session writer. */
    void attachAppender(RecordingSegmentAppender recordingAppender) {
        Objects.requireNonNull(recordingAppender, "recordingAppender");
        synchronized (captureStateLock) {
            if (isTerminal(status.get())) {
                throw new IllegalStateException("recording session is terminal: " + status.get());
            }
            if (!appender.compareAndSet(null, recordingAppender)) {
                throw new IllegalStateException("recording session already has a writer");
            }
        }
    }

    /** Starts the writer without exposing its thread or implementation type. */
    void startAppender() {
        RecordingSegmentAppender recordingAppender = appender.get();
        if (recordingAppender == null || isTerminal(status.get())) {
            throw new IllegalStateException("recording session has no active writer");
        }
        recordingAppender.startWriter();
    }

    /** Monotonic capture timestamp used to rebase packets in the writer. */
    long recordingStartCaptureTimeNanos() {
        return recordingStartNanos.get();
    }

    /** Begins a clean budget finalization and closes only new queue admission. */
    CompletionStage<RecordingSession> requestBudgetStop(ReplayCompletionReason reason) {
        Objects.requireNonNull(reason, "reason");
        requestedCompletionReason.compareAndSet(null, reason);
        CompletableFuture<RecordingSession> future = getOrCreateStopFuture();
        if (!status.compareAndSet(RecordingStatus.RECORDING, RecordingStatus.FINALIZING)) {
            return future;
        }
        finish(reason);
        return future;
    }

    /** Stores sealed local artifacts before finalization receives the session. */
    void attachSealedArtifacts(RecordingSegmentAppender.RecordingArtifacts artifacts) {
        Objects.requireNonNull(artifacts, "artifacts");
        if (!sealedArtifacts.compareAndSet(null, artifacts)) {
            throw new IllegalStateException("recording artifacts were already attached");
        }
        segmentCount.set(artifacts.segmentCount());
        checkpointCount.set(artifacts.checkpointCount());
    }

    public Optional<RecordingSegmentAppender.RecordingArtifacts> sealedArtifacts() {
        return Optional.ofNullable(sealedArtifacts.get());
    }

    Optional<ReplayCompletionReason> requestedCompletionReason() {
        return Optional.ofNullable(requestedCompletionReason.get());
    }

    /** Records an appender failure even when the session already drains. */
    boolean markWriterFailed(ReplayFailureCode code, String description) {
        Objects.requireNonNull(code, "code");
        String safeDescription = requireDescription(description);
        for (;;) {
            RecordingStatus current = status.get();
            if (current == RecordingStatus.FAILED || current == RecordingStatus.AVAILABLE
                    || current == RecordingStatus.DELETING) {
                return false;
            }
            if (status.compareAndSet(current, RecordingStatus.FAILED)) {
                failureCode.compareAndSet(null, code);
                failureDescription.compareAndSet(null, safeDescription);
                queue.closeForEnqueue();
                coordinator.unregister(id);
                coordinator.sessionUpdated(this);
                terminated();
                return true;
            }
        }
    }

    /** Completes the public stop stage after the finalizer callback returns. */
    void completeFinalization(RecordingSession result, Throwable failure) {
        CompletableFuture<RecordingSession> future = stopFuture.get();
        if (future == null) {
            return;
        }
        if (failure != null) {
            future.completeExceptionally(failure);
        } else {
            future.complete(result == null ? this : result);
        }
    }

    /** Returns the idempotent completion stage owned by the finalization path. */
    CompletionStage<RecordingSession> finalizationStage() {
        return getOrCreateStopFuture();
    }

    /**
     * Marks the first initialization/capture failure. FINALIZING and terminal
     * states are never reset by a late callback.
     */
    boolean markFailed(ReplayFailureCode code, String description) {
        Objects.requireNonNull(code, "code");
        String safeDescription = requireDescription(description);
        for (;;) {
            RecordingStatus current = status.get();
            if (current == RecordingStatus.FAILED || current == RecordingStatus.AVAILABLE
                    || current == RecordingStatus.DELETING || current == RecordingStatus.FINALIZING) {
                return false;
            }
            if (status.compareAndSet(current, RecordingStatus.FAILED)) {
                failureCode.compareAndSet(null, code);
                failureDescription.compareAndSet(null, safeDescription);
                queue.closeForEnqueue();
                coordinator.unregister(id);
                coordinator.sessionUpdated(this);
                terminated();
                return true;
            }
        }
    }

    /**
     * Releases the capture state that finalization no longer needs. The
     * session stays usable for status, metrics and failure inspection.
     */
    void releaseFinalizedState() {
        synchronized (captureStateLock) {
            appender.set(null);
            sealedArtifacts.set(null);
        }
    }

    /** Internal request snapshot for the writer and finalizer. */
    RecordingRequest request() {
        return request;
    }

    /** Internal queue hand-off for the recording writer. */
    SessionPacketQueue queue() {
        return queue;
    }

    /** Internal scope snapshot for diagnostics and the recording writer. */
    ResolvedRecordingScope resolvedScope() {
        return resolvedScope;
    }

    /** Records one completed segment without exposing mutable counters publicly. */
    void recordSegment() {
        segmentCount.incrementAndGet();
    }

    /**
     * Begins the recording at the closing point of its first checkpoint, which
     * is replay time zero, and counts that checkpoint.
     */
    void begin(long captureTimeNanos) {
        recordingStartNanos.set(captureTimeNanos);
        checkpointCount.incrementAndGet();
    }

    /** Completes when the recording has begun and this was published. Fails when it ends before that. */
    CompletableFuture<Void> begun() {
        return begun;
    }

    /**
     * Completes the finalizer-owned lifecycle edge after manifest publication.
     * This narrow hand-off is intentionally separate from ordinary recording
     * state transitions.
     */
    public boolean markAvailable() {
        boolean changed = status.compareAndSet(RecordingStatus.FINALIZING, RecordingStatus.AVAILABLE);
        if (changed) {
            coordinator.sessionUpdated(this);
            terminated();
        }
        return changed;
    }

    /**
     * Records a finalizer failure without allowing a late callback to reset an
     * already terminal session.
     */
    public boolean markFinalizerFailed(ReplayFailureCode code, String description) {
        Objects.requireNonNull(code, "code");
        String safeDescription = requireDescription(description);
        if (!status.compareAndSet(RecordingStatus.FINALIZING, RecordingStatus.FAILED)) {
            return false;
        }
        failureCode.compareAndSet(null, code);
        failureDescription.compareAndSet(null, safeDescription);
        queue.closeForEnqueue();
        coordinator.unregister(id);
        coordinator.sessionUpdated(this);
        terminated();
        return true;
    }

    /** Marks any non-terminal state failed when the runtime timeout expires. */
    boolean markShutdownFailed() {
        for (;;) {
            RecordingStatus current = status.get();
            if (current == RecordingStatus.AVAILABLE
                    || current == RecordingStatus.FAILED
                    || current == RecordingStatus.DELETING) {
                return false;
            }
            if (status.compareAndSet(current, RecordingStatus.FAILED)) {
                failureCode.compareAndSet(null, ReplayFailureCode.SERVER_CRASH);
                failureDescription.compareAndSet(
                        null, "recording finalization exceeded shutdown timeout");
                queue.closeForEnqueue();
                coordinator.unregister(id);
                coordinator.sessionUpdated(this);
                terminated();
                return true;
            }
        }
    }

    private static boolean isTerminal(RecordingStatus status) {
        return status == RecordingStatus.AVAILABLE
                || status == RecordingStatus.FAILED
                || status == RecordingStatus.DELETING;
    }

    private CompletableFuture<RecordingSession> getOrCreateStopFuture() {
        CompletableFuture<RecordingSession> existing = stopFuture.get();
        if (existing != null) {
            return existing;
        }
        CompletableFuture<RecordingSession> created = new CompletableFuture<>();
        if (stopFuture.compareAndSet(null, created)) {
            return created;
        }
        return stopFuture.get();
    }

    private static String requireDescription(String description) {
        Objects.requireNonNull(description, "description");
        if (description.isBlank()) {
            return "recording session failed";
        }
        return description.length() > 512 ? description.substring(0, 512) : description;
    }
}
