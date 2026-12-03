package dev.voldechse.replayframework.core.inspect.remote;

import dev.voldechse.replayframework.api.diagnostics.inspect.PacketInspection;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketInspectionService;
import dev.voldechse.replayframework.api.diagnostics.inspect.remote.RemoteInspectionEnd;
import dev.voldechse.replayframework.api.diagnostics.inspect.remote.RemoteInspectionListener;
import dev.voldechse.replayframework.api.diagnostics.inspect.remote.RemoteInspectionService;
import dev.voldechse.replayframework.api.diagnostics.inspect.remote.RemoteInspectionSession;
import dev.voldechse.replayframework.api.id.ReplayId;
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

/**
 * Opens sessions at the relay for inspections of the packet inspection
 * service, whose limit of open inspections therefore limits the sessions.
 */
public final class DefaultRemoteInspectionService implements RemoteInspectionService, AutoCloseable {

    private static final long SHUTDOWN_SECONDS = 3;

    /**
     * What remote inspections need beyond the inspection itself.
     *
     * @param relay reaches the relay
     * @param viewerUrl address of the viewer, for the links
     * @param lifetime when unused sessions end
     */
    public record Access(RelayConnector relay, URI viewerUrl, LifetimePolicy lifetime) {

        /** Requires every value. */
        public Access {
            Objects.requireNonNull(relay, "relay");
            Objects.requireNonNull(viewerUrl, "viewerUrl");
            Objects.requireNonNull(lifetime, "lifetime");
        }
    }

    private final PacketInspectionService inspections;
    private final Optional<Access> access;
    private final Executor callbacks;
    private final ScheduledThreadPoolExecutor timer;
    private final Set<RelayInspectionSession> sessions = ConcurrentHashMap.newKeySet();
    private volatile boolean closed;

    /**
     * Creates the service.
     *
     * @param inspections opens the replays; switched off, no session starts
     * @param access the relay and viewer; empty when none is configured
     * @param callbacks executor on which listeners are called
     */
    public DefaultRemoteInspectionService(
            PacketInspectionService inspections, Optional<Access> access, Executor callbacks) {
        this.inspections = Objects.requireNonNull(inspections, "inspections");
        this.access = Objects.requireNonNull(access, "access");
        this.callbacks = Objects.requireNonNull(callbacks, "callbacks");
        this.timer = new ScheduledThreadPoolExecutor(
                1, Thread.ofPlatform().daemon().name("replay-inspection-", 0).factory());
        timer.setRemoveOnCancelPolicy(true);
    }

    @Override
    public boolean available() {
        return inspections.enabled() && access.isPresent();
    }

    @Override
    public CompletionStage<RemoteInspectionSession> start(ReplayId replayId, RemoteInspectionListener listener) {
        Objects.requireNonNull(replayId, "replayId");
        Objects.requireNonNull(listener, "listener");
        if (!available()) {
            return CompletableFuture.failedFuture(new IllegalStateException(
                    "remote inspection is not configured (diagnostics.inspector)"));
        }
        if (closed) {
            return CompletableFuture.failedFuture(new IllegalStateException("remote inspection is shut down"));
        }
        return inspections.open(replayId)
                .thenCompose(inspection -> connect(access.orElseThrow(), replayId, inspection, listener));
    }

    /** Ends every session, telling its browsers. */
    @Override
    public void close() {
        closed = true;
        CompletableFuture<?>[] ending = List.copyOf(sessions).stream()
                .map(session -> {
                    session.end(RemoteInspectionEnd.Reason.SHUTDOWN);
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

    private CompletionStage<RemoteInspectionSession> connect(
            Access configured, ReplayId replayId, PacketInspection inspection, RemoteInspectionListener listener) {
        CompletionStage<RemoteInspectionSession> connecting;
        try {
            RelayInspectionSession session = new RelayInspectionSession(
                    replayId, inspection, listener, configured.lifetime(), timer, callbacks, sessions::remove);
            connecting = configured.relay().connect(session).thenApply(connection -> {
                sessions.add(session);
                session.attach(connection, configured.viewerUrl());
                if (closed) {
                    session.end(RemoteInspectionEnd.Reason.SHUTDOWN);
                    throw new IllegalStateException("remote inspection is shut down");
                }
                return session;
            });
        } catch (RuntimeException failure) {
            connecting = CompletableFuture.failedFuture(failure);
        }
        return connecting.whenComplete((session, failure) -> {
            if (failure != null) {
                inspection.close();
            }
        });
    }
}
