package dev.voldechse.replayframework.core.metadata.edit;

import dev.voldechse.replayframework.api.failure.FeatureUnavailableException;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.metadata.ReplayMetadata;
import dev.voldechse.replayframework.api.metadata.ReplayMetadataService;
import dev.voldechse.replayframework.api.metadata.editor.MetadataEditorListener;
import dev.voldechse.replayframework.api.metadata.editor.MetadataEditorService;
import dev.voldechse.replayframework.api.metadata.editor.MetadataEditorSession;
import dev.voldechse.replayframework.api.metadata.editor.MetadataProposal;
import dev.voldechse.replayframework.api.remote.RemoteSession;
import dev.voldechse.replayframework.api.remote.RemoteSessionEnd;
import dev.voldechse.replayframework.core.async.Background;
import dev.voldechse.replayframework.core.metadata.MetadataRegistry;
import dev.voldechse.replayframework.core.port.MetadataRepository;
import dev.voldechse.replayframework.core.remote.LifetimePolicy;
import dev.voldechse.replayframework.core.remote.RelaySessions;
import java.net.URI;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;

/** Opens relay sessions that edit the metadata of one replay each. */
public final class DefaultMetadataEditorService implements MetadataEditorService {

    /** Editors that can be open at the same time. */
    public static final int MAX_OPEN = 4;

    private final boolean enabled;
    private final ReplayMetadataService metadata;
    private final MetadataRepository repository;
    private final MetadataRegistry registry;
    private final RelaySessions sessions;
    private final LifetimePolicy lifetime;
    private final Executor executor;
    private final Semaphore free = new Semaphore(MAX_OPEN);

    /**
     * Creates the service.
     *
     * @param enabled whether the configuration allows editors
     * @param metadata writes confirmed changes
     * @param repository reads the stored metadata and its history
     * @param registry the registered keys
     * @param sessions opens the sessions, without a relay none starts
     * @param lifetime when unused sessions end
     * @param executor runs the calls to listeners and the work on the catalog
     */
    public DefaultMetadataEditorService(
            boolean enabled,
            ReplayMetadataService metadata,
            MetadataRepository repository,
            MetadataRegistry registry,
            RelaySessions sessions,
            LifetimePolicy lifetime,
            Executor executor) {
        this.enabled = enabled;
        this.metadata = Objects.requireNonNull(metadata, "metadata");
        this.repository = Objects.requireNonNull(repository, "repository");
        this.registry = Objects.requireNonNull(registry, "registry");
        this.sessions = Objects.requireNonNull(sessions, "sessions");
        this.lifetime = Objects.requireNonNull(lifetime, "lifetime");
        this.executor = Objects.requireNonNull(executor, "executor");
    }

    @Override
    public boolean available() {
        return enabled && sessions.available();
    }

    @Override
    public CompletionStage<MetadataEditorSession> start(ReplayId replayId, MetadataEditorListener listener) {
        Objects.requireNonNull(replayId, "replayId");
        Objects.requireNonNull(listener, "listener");
        if (!available()) {
            return CompletableFuture.failedFuture(
                    new FeatureUnavailableException("metadata editing is not configured (editor and relay)"));
        }
        if (!free.tryAcquire()) {
            return CompletableFuture.failedFuture(
                    new FeatureUnavailableException("too many editors are open (" + MAX_OPEN + ")"));
        }
        MetadataDesk desk = new MetadataDesk(
                replayId, metadata, repository, registry,
                () -> executor.execute(listener::changeProposed), System::nanoTime);
        AtomicBoolean released = new AtomicBoolean();
        EditorProtocol protocol = new EditorProtocol(desk, executor, () -> {
            if (released.compareAndSet(false, true)) {
                free.release();
            }
        });
        // Reading first: a replay that cannot be edited gets no session.
        return Background.supply(executor, desk::view)
                .whenComplete((view, failure) -> {
                    if (failure != null) {
                        protocol.close();
                    }
                })
                .thenCompose(view -> sessions.open(replayId, protocol, lifetime, listener))
                .thenApply(session -> new Session(session, desk, executor));
    }

    /** A relay session with the desk it serves. */
    private record Session(RemoteSession session, MetadataDesk desk, Executor executor)
            implements MetadataEditorSession {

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
        public void close() {
            session.close();
        }

        @Override
        public Optional<MetadataProposal> proposal(String code) {
            return desk.proposal(code);
        }

        @Override
        public CompletionStage<ReplayMetadata> apply(String code) {
            return Background.supply(executor, () -> desk.apply(code));
        }

        @Override
        public boolean discard(String code) {
            return desk.discard(code);
        }

        @Override
        public String toString() {
            return session.toString();
        }
    }
}
