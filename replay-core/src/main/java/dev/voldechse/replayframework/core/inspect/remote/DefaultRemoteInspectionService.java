package dev.voldechse.replayframework.core.inspect.remote;

import dev.voldechse.replayframework.api.failure.FeatureUnavailableException;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketInspectionService;
import dev.voldechse.replayframework.api.diagnostics.inspect.remote.RemoteInspectionService;
import dev.voldechse.replayframework.api.diagnostics.inspect.remote.RemoteInspectionSession;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.remote.RemoteSession;
import dev.voldechse.replayframework.api.remote.RemoteSessionEnd;
import dev.voldechse.replayframework.api.remote.RemoteSessionListener;
import dev.voldechse.replayframework.core.remote.LifetimePolicy;
import dev.voldechse.replayframework.core.remote.RelaySessions;
import java.net.URI;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/**
 * Opens relay sessions for inspections of the packet inspection service,
 * whose limit of open inspections therefore limits these sessions.
 */
public final class DefaultRemoteInspectionService implements RemoteInspectionService {

    private final PacketInspectionService inspections;
    private final RelaySessions sessions;
    private final LifetimePolicy lifetime;

    /**
     * Creates the service.
     *
     * @param inspections opens the replays; switched off, no session starts
     * @param sessions opens the sessions; without a relay none starts
     * @param lifetime when unused sessions end
     */
    public DefaultRemoteInspectionService(
            PacketInspectionService inspections, RelaySessions sessions, LifetimePolicy lifetime) {
        this.inspections = Objects.requireNonNull(inspections, "inspections");
        this.sessions = Objects.requireNonNull(sessions, "sessions");
        this.lifetime = Objects.requireNonNull(lifetime, "lifetime");
    }

    @Override
    public boolean available() {
        return inspections.enabled() && sessions.available();
    }

    @Override
    public CompletionStage<RemoteInspectionSession> start(ReplayId replayId, RemoteSessionListener listener) {
        Objects.requireNonNull(replayId, "replayId");
        Objects.requireNonNull(listener, "listener");
        if (!available()) {
            return CompletableFuture.failedFuture(new FeatureUnavailableException(
                    "remote inspection is not configured (diagnostics.inspector and relay)"));
        }
        return inspections.open(replayId).thenCompose(inspection -> {
            InspectorProtocol protocol = new InspectorProtocol(inspection);
            return sessions.open(replayId, protocol, lifetime, listener)
                    .thenApply(session -> new Session(session, protocol));
        });
    }

    /** A relay session with what only an inspection can tell. */
    private record Session(RemoteSession session, InspectorProtocol protocol) implements RemoteInspectionSession {

        @Override
        public ReplayId replayId() {
            return session.replayId();
        }

        @Override
        public URI link() {
            return session.link();
        }

        @Override
        public CompletionStage<RemoteSessionEnd> ended() {
            return session.ended();
        }

        @Override
        public int packetsOpened() {
            return protocol.packetsOpened();
        }

        @Override
        public void close() {
            session.close();
        }

        @Override
        public String toString() {
            return session.toString();
        }
    }
}
