package dev.voldechse.replayframework.core.remote;

import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.remote.RemoteSession;
import dev.voldechse.replayframework.api.remote.RemoteSessionEnd;
import dev.voldechse.replayframework.api.remote.RemoteSessionListener;
import dev.voldechse.replayframework.core.replay.removal.LocalReplayData;
import java.net.URI;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * Opens sessions at the relay, whatever protocol they speak, and ends them
 * all when the server stops.
 */
public final class RelaySessions implements LocalReplayData, AutoCloseable {

    private static final long SHUTDOWN_SECONDS = 3;

    /**
     * Where sessions are opened.
     *
     * @param relay reaches the relay
     * @param viewerUrl address of the viewer, for the links
     */
    public record Access(RelayConnector relay, URI viewerUrl) {

        /** Requires every value. */
        public Access {
            Objects.requireNonNull(relay, "relay");
            Objects.requireNonNull(viewerUrl, "viewerUrl");
        }
    }

    private final Optional<Access> access;
    private final Executor callbacks;
    private final ScheduledThreadPoolExecutor timer;
    private final Set<RelaySession> sessions = ConcurrentHashMap.newKeySet();
    private volatile boolean closed;

    /**
     * Creates the sessions.
     *
     * @param access the relay and viewer; empty when none is configured
     * @param callbacks executor on which listeners are called
     */
    public RelaySessions(Optional<Access> access, Executor callbacks) {
        this.access = Objects.requireNonNull(access, "access");
        this.callbacks = Objects.requireNonNull(callbacks, "callbacks");
        this.timer = new ScheduledThreadPoolExecutor(
                1, Thread.ofPlatform().daemon().name("replay-session-", 0).factory());
        timer.setRemoveOnCancelPolicy(true);
    }

    /**
     * Whether a relay is configured.
     *
     * @return {@code false} when {@link #open} always fails
     */
    public boolean available() {
        return access.isPresent();
    }

    /**
     * Opens a session.
     *
     * @param replayId the replay of the session
     * @param protocol what its browsers can ask for; closed when the session
     *                 ends, or at once when none can be opened
     * @param lifetime when the unused session ends
     * @param listener told about browsers
     * @return the session
     */
    public CompletionStage<RemoteSession> open(
            ReplayId replayId, SessionProtocol protocol, LifetimePolicy lifetime, RemoteSessionListener listener) {
        Objects.requireNonNull(protocol, "protocol");
        CompletionStage<RemoteSession> opening;
        try {
            if (closed) {
                throw new IllegalStateException("remote sessions are shut down");
            }
            Access configured = access.orElseThrow(
                    () -> new IllegalStateException("no relay is configured (relay.token)"));
            RelaySession session = new RelaySession(
                    replayId, protocol, listener, lifetime, timer, callbacks, sessions::remove);
            opening = configured.relay().connect(session.address(), session).thenApply(connection -> {
                sessions.add(session);
                session.attach(connection, configured.viewerUrl());
                if (closed) {
                    session.end(RemoteSessionEnd.Reason.SHUTDOWN);
                    throw new IllegalStateException("remote sessions are shut down");
                }
                return session;
            });
        } catch (RuntimeException failure) {
            opening = CompletableFuture.failedFuture(failure);
        }
        return opening.whenComplete((session, failure) -> {
            if (failure != null) {
                protocol.close();
            }
        });
    }

    /** The replays browsers have a session for. */
    @Override
    public Set<ReplayId> replays() {
        return sessions.stream().map(RelaySession::replayId).collect(Collectors.toSet());
    }

    /** Ends the sessions of a deleted replay, telling their browsers. */
    @Override
    public void drop(ReplayId replay) {
        List.copyOf(sessions).stream()
                .filter(session -> session.replayId().equals(replay))
                .forEach(session -> session.end(RemoteSessionEnd.Reason.REPLAY_DELETED));
    }

    /** Ends every session, telling its browsers, and releases the relay. */
    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        CompletableFuture<?>[] ending = List.copyOf(sessions).stream()
                .map(session -> {
                    session.end(RemoteSessionEnd.Reason.SHUTDOWN);
                    return session.ended().toCompletableFuture();
                })
                .toArray(CompletableFuture[]::new);
        try {
            CompletableFuture.allOf(ending)
                    .completeOnTimeout(null, SHUTDOWN_SECONDS, TimeUnit.SECONDS)
                    .join();
        } finally {
            access.ifPresent(configured -> configured.relay().close());
            timer.shutdownNow();
        }
    }
}
