package dev.voldechse.replayframework.core.playback;

import dev.voldechse.replayframework.adapter.ReplayAdapter;
import dev.voldechse.replayframework.api.event.ReplayEventPublisher;
import dev.voldechse.replayframework.api.failure.ReplayFailureCode;
import dev.voldechse.replayframework.api.id.PlaybackSessionId;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.playback.PlaybackEndReason;
import dev.voldechse.replayframework.api.playback.PlaybackRequest;
import dev.voldechse.replayframework.api.playback.PlaybackService;
import dev.voldechse.replayframework.api.playback.PlaybackSession;
import dev.voldechse.replayframework.api.playback.PlaybackSnapshot;
import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.api.playback.PlaybackStatus;
import dev.voldechse.replayframework.core.async.Background;
import dev.voldechse.replayframework.core.diagnostics.ReplayDiagnostics;
import dev.voldechse.replayframework.core.failure.FailureTranslator;
import dev.voldechse.replayframework.core.playback.metrics.PlaybackDiagnosticsSettings;
import dev.voldechse.replayframework.core.playback.session.PlaybackCoordinator;
import dev.voldechse.replayframework.core.playback.session.PlaybackEventDispatcher;
import dev.voldechse.replayframework.core.playback.session.SessionAssembly;
import dev.voldechse.replayframework.core.playback.timeline.PlaybackTimeline;
import dev.voldechse.replayframework.core.playback.viewer.ObserverPlacementService;
import dev.voldechse.replayframework.core.reading.ReplayOpener;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import org.bukkit.entity.Player;

/** Opens and manages one isolated playback graph per viewer. */
final class DefaultPlaybackService implements PlaybackService {

    private final ReplayOpener opener;
    private final Executor executor;
    private final PlaybackCoordinator coordinator;
    private final PlaybackEventDispatcher eventDispatcher;
    private final ReplayDiagnostics diagnostics;
    private final SessionAssembly.Services assemblyServices;

    DefaultPlaybackService(
            ReplayOpener opener,
            ReplayAdapter adapter,
            Executor executor,
            PlaybackCoordinator coordinator,
            PlaybackEventDispatcher eventDispatcher,
            ReplayDiagnostics diagnostics,
            ObserverPlacementService observerPlacementService,
            PlaybackDiagnosticsSettings diagnosticsSettings) {
        this.opener = Objects.requireNonNull(opener, "opener");
        this.executor = Objects.requireNonNull(executor, "executor");
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
        this.eventDispatcher = Objects.requireNonNull(eventDispatcher, "eventDispatcher");
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
        this.assemblyServices = new SessionAssembly.Services(
                adapter,
                executor,
                coordinator,
                eventDispatcher,
                diagnostics,
                observerPlacementService,
                diagnosticsSettings);
    }

    @Override
    public CompletionStage<PlaybackSession> open(PlaybackRequest request) {
        final PlaybackRequest validatedRequest;
        final UUID viewerId;
        final PlaybackSessionId sessionId = PlaybackSessionId.random();
        try {
            validatedRequest = Objects.requireNonNull(request, "request");
            Player viewer = Objects.requireNonNull(validatedRequest.viewer(), "request.viewer");
            viewerId = Objects.requireNonNull(viewer.getUniqueId(), "request.viewer.uniqueId");
            coordinator.reserve(sessionId, viewerId);
        } catch (RuntimeException exception) {
            return CompletableFuture.failedFuture(exception);
        }

        CompletableFuture<ReplayEventPublisher.PlaybackCompleted> completion = new CompletableFuture<>();
        SessionAssembly assembly = new SessionAssembly(
                assemblyServices,
                sessionId,
                viewerId,
                validatedRequest,
                timelineListener(sessionId, validatedRequest.replayId(), viewerId, completion),
                completion);
        return Background.supply(executor, validatedRequest.replayId(), () -> {
            boolean opened = false;
            try {
                PlaybackSession session = assembly.assemble(opener.open(validatedRequest.replayId()));
                opened = true;
                eventDispatcher.opened(sessionId, validatedRequest.replayId(), viewerId, session.snapshot());
                return session;
            } finally {
                if (!opened) {
                    assembly.closeAfterFailure();
                    coordinator.release(sessionId, viewerId);
                }
            }
        });
    }

    /**
     * Closes the session of a viewer who left the server and reports its
     * completion on the calling thread. A session still opening fails to
     * register and its open stage fails.
     */
    void viewerDisconnected(UUID viewerId) {
        coordinator.viewerDisconnected(Objects.requireNonNull(viewerId, "viewerId"));
    }

    @Override
    public Optional<PlaybackSession> active(PlaybackSessionId id) {
        return coordinator.active(Objects.requireNonNull(id, "id"));
    }

    /** Stops new viewer work and closes all sessions owned by this runtime. */
    CompletionStage<Void> shutdown() {
        diagnostics.beginQuiesce();
        return coordinator.closeAll();
    }

    private PlaybackTimeline.Listener timelineListener(
            PlaybackSessionId sessionId,
            ReplayId replayId,
            UUID viewerId,
            CompletableFuture<ReplayEventPublisher.PlaybackCompleted> completion) {
        return new PlaybackTimeline.Listener() {
            @Override
            public void onStatusChanged(
                    PlaybackStatus previous,
                    PlaybackStatus current,
                    PlaybackSnapshot snapshot) {
                eventDispatcher.statusChanged(
                        sessionId,
                        replayId,
                        viewerId,
                        previous,
                        current,
                        snapshot);
                updateDiagnostics(sessionId);
            }

            @Override
            public void onSpeedChanged(
                    PlaybackSpeed previous,
                    PlaybackSpeed current,
                    PlaybackSnapshot snapshot) {
                eventDispatcher.speedChanged(
                        sessionId,
                        replayId,
                        viewerId,
                        previous,
                        current,
                        snapshot);
                updateDiagnostics(sessionId);
            }

            @Override
            public void onSeeked(Duration requestedPosition, PlaybackSnapshot snapshot) {
                eventDispatcher.seeked(
                        sessionId,
                        replayId,
                        viewerId,
                        requestedPosition,
                        snapshot.position(),
                        snapshot);
                updateDiagnostics(sessionId);
            }

            @Override
            public void onBufferChanged(PlaybackSnapshot snapshot) {
                eventDispatcher.bufferChanged(sessionId, replayId, viewerId, snapshot);
                updateDiagnostics(sessionId);
            }

            @Override
            public void onCompleted(PlaybackSnapshot snapshot, PlaybackEndReason reason, Throwable failure) {
                // A close may race a failure: the final status decides, and
                // only a FAILED session carries a reason FAILED and a code.
                boolean failed = snapshot.status() == PlaybackStatus.FAILED;
                PlaybackEndReason endReason = failed
                        ? PlaybackEndReason.FAILED
                        : reason == PlaybackEndReason.FAILED ? PlaybackEndReason.CLOSED : reason;
                ReplayEventPublisher.PlaybackCompleted completed = new ReplayEventPublisher.PlaybackCompleted(
                        sessionId,
                        replayId,
                        viewerId,
                        snapshot.status(),
                        endReason,
                        snapshot,
                        failed
                                ? Optional.of(failure == null
                                        ? ReplayFailureCode.INTERNAL_ERROR
                                        : FailureTranslator.codeOf(replayId, failure))
                                : Optional.empty(),
                        Instant.now());
                // The session's own stage first: its owner acts before general listeners.
                completion.complete(completed);
                eventDispatcher.completed(completed);
                coordinator.release(sessionId, viewerId);
                diagnostics.playbackFinished(sessionId);
            }
        };
    }

    private void updateDiagnostics(PlaybackSessionId sessionId) {
        coordinator.registered(sessionId).ifPresent(diagnostics::playbackUpdated);
    }
}
