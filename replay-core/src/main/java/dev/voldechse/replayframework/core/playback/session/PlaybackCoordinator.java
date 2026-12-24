package dev.voldechse.replayframework.core.playback.session;

import dev.voldechse.replayframework.api.failure.FeatureUnavailableException;
import dev.voldechse.replayframework.api.id.PlaybackSessionId;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.playback.PlaybackEndReason;
import dev.voldechse.replayframework.api.playback.PlaybackSession;
import dev.voldechse.replayframework.api.playback.PlaybackStatus;
import dev.voldechse.replayframework.api.playback.ViewerBusyException;
import dev.voldechse.replayframework.core.replay.removal.LocalReplayData;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

/** Coordinates in-memory playback ownership for one runtime instance. */
public final class PlaybackCoordinator implements LocalReplayData {

    private final ConcurrentMap<PlaybackSessionId, PlaybackSession> bySessionId =
            new ConcurrentHashMap<>();
    private final ConcurrentMap<UUID, PlaybackSessionId> byViewerId =
            new ConcurrentHashMap<>();
    private final AtomicBoolean closed = new AtomicBoolean();
    private final Object lifecycleLock = new Object();

    /** Reserves one viewer for a session before asynchronous opening begins. */
    public void reserve(PlaybackSessionId sessionId, UUID viewerId) {
        Objects.requireNonNull(sessionId, "sessionId");
        Objects.requireNonNull(viewerId, "viewerId");
        PlaybackSessionId existing;
        synchronized (lifecycleLock) {
            if (closed.get()) {
                throw new FeatureUnavailableException("playback is shut down");
            }
            existing = byViewerId.putIfAbsent(viewerId, sessionId);
        }
        if (existing != null) {
            throw new ViewerBusyException(viewerId, existing);
        }
    }

    /** Registers a session only after its viewer reservation has been established. */
    void register(PlaybackSession session) {
        Objects.requireNonNull(session, "session");
        synchronized (lifecycleLock) {
            if (closed.get()) {
                throw new FeatureUnavailableException("playback is shut down");
            }
            PlaybackSessionId reserved = byViewerId.get(session.viewerId());
            if (!session.id().equals(reserved)) {
                throw new IllegalStateException("playback session has no matching viewer reservation");
            }
            PlaybackSession existing = bySessionId.putIfAbsent(session.id(), session);
            if (existing != null) {
                throw new IllegalStateException("playback session is already registered: " + session.id());
            }
        }
    }

    /** Returns one managed, non-terminal playback session without performing I/O. */
    public Optional<PlaybackSession> active(PlaybackSessionId sessionId) {
        Objects.requireNonNull(sessionId, "sessionId");
        PlaybackSession session = bySessionId.get(sessionId);
        if (session == null) {
            return Optional.empty();
        }
        PlaybackStatus status = session.snapshot().status();
        if (status == PlaybackStatus.CLOSED || status == PlaybackStatus.FAILED) {
            return Optional.empty();
        }
        return Optional.of(session);
    }

    /** Returns a registered session without requesting a snapshot from its timeline. */
    public Optional<PlaybackSession> registered(PlaybackSessionId sessionId) {
        Objects.requireNonNull(sessionId, "sessionId");
        return Optional.ofNullable(bySessionId.get(sessionId));
    }

    /** Removes only the supplied session and never a newer session for the same viewer. */
    public void release(PlaybackSessionId sessionId, UUID viewerId) {
        Objects.requireNonNull(sessionId, "sessionId");
        Objects.requireNonNull(viewerId, "viewerId");
        byViewerId.remove(viewerId, sessionId);
        bySessionId.remove(sessionId);
    }

    /**
     * Ends the playback of a viewer who left the server. A registered session
     * is closed at once and reports its completion on the calling thread. A
     * session still opening loses its reservation, so it fails to register.
     */
    public void viewerDisconnected(UUID viewerId) {
        Objects.requireNonNull(viewerId, "viewerId");
        PlaybackSession session;
        synchronized (lifecycleLock) {
            PlaybackSessionId sessionId = byViewerId.remove(viewerId);
            session = sessionId == null ? null : bySessionId.get(sessionId);
        }
        if (session != null) {
            closeNow(session, PlaybackEndReason.VIEWER_DISCONNECTED);
        }
    }

    /**
     * Closes every currently registered viewer session during runtime
     * shutdown. Their completions reach listeners on the calling thread before
     * this method returns. The returned stage completes once their resources
     * are freed.
     */
    public CompletionStage<Void> closeAll() {
        List<PlaybackSession> sessions;
        synchronized (lifecycleLock) {
            closed.set(true);
            sessions = List.copyOf(bySessionId.values());
        }
        List<CompletionStage<?>> closes = new ArrayList<>();
        for (PlaybackSession session : sessions) {
            try {
                closes.add(closeNow(session, PlaybackEndReason.RUNTIME_SHUTDOWN)
                        .handle((ignored, failure) -> null));
            } catch (RuntimeException ignored) {
                // Individual session cleanup must not prevent remaining viewers from closing.
            }
        }
        bySessionId.clear();
        byViewerId.clear();
        if (closes.isEmpty()) {
            return CompletableFuture.completedFuture(null);
        }
        CompletableFuture<?>[] stages = closes.stream()
                .map(CompletionStage::toCompletableFuture)
                .toArray(CompletableFuture[]::new);
        return CompletableFuture.allOf(stages);
    }

    /** The replays that are being played. */
    @Override
    public Set<ReplayId> replays() {
        return bySessionId.values().stream().map(PlaybackSession::replayId).collect(Collectors.toSet());
    }

    /** Ends the playbacks of a deleted replay. Each frees what it held afterwards. */
    @Override
    public void drop(ReplayId replay) {
        for (PlaybackSession session : List.copyOf(bySessionId.values())) {
            if (!session.replayId().equals(replay)) {
                continue;
            }
            if (session instanceof DefaultPlaybackSession owned) {
                owned.close(PlaybackEndReason.REPLAY_DELETED);
            } else {
                session.close();
            }
        }
    }

    private static CompletionStage<?> closeNow(PlaybackSession session, PlaybackEndReason reason) {
        return session instanceof DefaultPlaybackSession owned
                ? owned.closeNow(reason)
                : session.close();
    }
}
