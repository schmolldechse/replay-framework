package dev.voldechse.replayframework.core.recording;

import dev.voldechse.replayframework.api.ReplayDefaults;
import dev.voldechse.replayframework.api.recording.RecordingOptions;
import dev.voldechse.replayframework.api.recording.ReplayBudget;
import dev.voldechse.replayframework.api.playback.PlaybackBufferOptions;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.google.gson.JsonObject;
import dev.voldechse.replayframework.core.diagnostics.ReplayDiagnostics;
import dev.voldechse.replayframework.adapter.AdapterDescriptor;
import dev.voldechse.replayframework.adapter.CaptureBridge;
import dev.voldechse.replayframework.adapter.CaptureContext;
import dev.voldechse.replayframework.adapter.BarrierCheckpointResult;
import dev.voldechse.replayframework.adapter.CaptureSubject;
import dev.voldechse.replayframework.adapter.CheckpointEncoder;
import dev.voldechse.replayframework.adapter.CheckpointTask;
import dev.voldechse.replayframework.adapter.PacketDescriptor;
import dev.voldechse.replayframework.adapter.PacketDisposition;
import dev.voldechse.replayframework.adapter.PacketRegistry;
import dev.voldechse.replayframework.adapter.PlaybackBridge;
import dev.voldechse.replayframework.adapter.ReplayAdapter;
import dev.voldechse.replayframework.api.id.RecordingSessionId;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.query.ReplayPage;
import dev.voldechse.replayframework.api.query.ReplayQuery;
import dev.voldechse.replayframework.api.recording.CapturePolicy;
import dev.voldechse.replayframework.api.recording.RecordingRequest;
import dev.voldechse.replayframework.api.recording.RecordingScope;
import dev.voldechse.replayframework.api.recording.RecordingSession;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.api.recording.ReplayCompletionReason;
import dev.voldechse.replayframework.api.failure.ReplayFailureCode;
import dev.voldechse.replayframework.api.replay.ReplayStorageBackend;
import dev.voldechse.replayframework.core.capture.CaptureRouter;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.PacketPhase;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.track.TrackKey;
import dev.voldechse.replayframework.format.track.TrackSubject;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

final class RecordingCoordinatorTest {

    private static final ReplayDefaults DEFAULTS = new ReplayDefaults(
            ReplayBudget.builder().maxSegmentBytes(64L).build(),
            RecordingOptions.defaults(),
            PlaybackBufferOptions.builder().build());

    private static final Path STAGING = createStagingRoot();

    private static Path createStagingRoot() {
        try {
            Path root = Files.createTempDirectory("recording-coordinator-test");
            root.toFile().deleteOnExit();
            return root;
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    @Test
    void startActivatesOnlyAfterRecordingTransition() {
        TestRepository repository = new TestRepository();
        CompletableFuture<dev.voldechse.replayframework.core.port.ReplayRepository.ReplayRow>
                pendingTransition = new CompletableFuture<>();
        repository.transitionResult = pendingTransition;
        AtomicReference<RecordingCoordinator> coordinatorRef = new AtomicReference<>();
        PacketRegistry registry = registry();
        CaptureRouter router = new CaptureRouter(
                registry,
                failure -> coordinatorRef.get().onAdapterFailure(failure),
                (id, failure) -> coordinatorRef.get().onSinkFailure(id, failure));
        RecordingCoordinator coordinator = coordinator(
                router,
                registry,
                repository,
                recordingRequest -> {
                    repository.events.add("scope");
                    return CompletableFuture.completedFuture(resolved(request(1024L)));
                },
                (session, reason) -> CompletableFuture.completedFuture(session));
        coordinatorRef.set(coordinator);

        CompletionStage<? extends RecordingSession> start = coordinator.start(request(1024L));
        assertFalse(start.toCompletableFuture().isDone());
        router.accept(packet(RecordingSessionId.random()));

        pendingTransition.complete(null);

        RecordingSession session = start.toCompletableFuture().join();
        assertEquals(RecordingStatus.RECORDING, session.status());
        assertEquals(0L, session.metrics().packetCount());
        router.accept(packet(session.id()));
        assertEquals(1L, session.metrics().packetCount());
        assertEquals(List.of("create", "scope", "transition", "checkpoint"), repository.events);
    }

    @Test
    void startWaitsForTheWatchBeforePlanningSubjectsInTheFirstCheckpoint() throws Exception {
        TestRepository repository = new TestRepository();
        PacketRegistry registry = registry();
        AtomicReference<RecordingCoordinator> coordinatorRef = new AtomicReference<>();
        CaptureRouter router = new CaptureRouter(
                registry,
                failure -> coordinatorRef.get().onAdapterFailure(failure),
                (id, failure) -> coordinatorRef.get().onSinkFailure(id, failure));
        CompletableFuture<Void> ready = new CompletableFuture<>();
        TrackSubject subject = TrackSubject.player(UUID.randomUUID());
        CaptureSubject captured = new CaptureSubject(subject, "Alex");
        AtomicReference<List<CheckpointTask>> firstTasks = new AtomicReference<>();
        CheckpointEncoder encoder = request -> {
            firstTasks.compareAndSet(null, request.tasks());
            TrackKey key = TrackKey.subject(subject);
            RawPacketFrame frame = new RawPacketFrame(
                    0L, 0L, 0, PacketPhase.PLAY, 2, PacketPayload.copyOf(new byte[] {1}));
            return CompletableFuture.completedFuture(CheckpointCaptures.at(
                    0L, 0L, Map.of(key, new BarrierCheckpointResult.Subject(key, captured, List.of(frame)))));
        };
        dev.voldechse.replayframework.adapter.SceneObservation observation = request ->
                new dev.voldechse.replayframework.adapter.SceneObservation.Watch() {
                    @Override
                    public RecordingScope coverage() {
                        return request.scope();
                    }

                    @Override
                    public Set<TrackSubject> subjects() {
                        return ready.isDone() ? Set.of(subject) : Set.of();
                    }

                    @Override
                    public CompletionStage<Void> ready() {
                        return ready;
                    }

                    @Override
                    public void close() {
                    }
                };
        RecordingCoordinator coordinator = coordinator(
                router,
                registry,
                repository,
                recordingRequest -> CompletableFuture.completedFuture(resolved(request(1024L))),
                (session, reason) -> CompletableFuture.completedFuture(session),
                encoder,
                new ReplayDiagnostics(),
                observation);
        coordinatorRef.set(coordinator);

        CompletionStage<? extends RecordingSession> start = coordinator.start(request(1024L));
        assertFalse(start.toCompletableFuture().isDone(), "start must wait for the watch");
        assertTrue(firstTasks.get() == null, "no checkpoint may be planned before the watch is ready");

        ready.complete(null);

        RecordingSession session = start.toCompletableFuture().orTimeout(5, TimeUnit.SECONDS).join();
        assertEquals(RecordingStatus.RECORDING, session.status());
        assertTrue(firstTasks.get().stream().anyMatch(task ->
                task instanceof CheckpointTask.Subject subjectTask
                        && subjectTask.subject().equals(subject)));
        session.stop().toCompletableFuture().orTimeout(5, TimeUnit.SECONDS).join();
    }

    @Test
    void firstCheckpointFailureFailsCatalogAndLeavesRouterEmpty() {
        TestRepository repository = new TestRepository();
        PacketRegistry registry = registry();
        AtomicReference<RecordingCoordinator> coordinatorRef = new AtomicReference<>();
        CaptureRouter router = new CaptureRouter(
                registry,
                failure -> coordinatorRef.get().onAdapterFailure(failure),
                (id, failure) -> coordinatorRef.get().onSinkFailure(id, failure));
        RecordingCoordinator coordinator = coordinator(
                router,
                registry,
                repository,
                recordingRequest -> CompletableFuture.completedFuture(resolved(request(1024L))),
                (session, reason) -> CompletableFuture.completedFuture(session),
                request -> CompletableFuture.failedFuture(new IllegalStateException("checkpoint")));
        coordinatorRef.set(coordinator);

        java.util.concurrent.CompletionException failure = assertThrows(
                java.util.concurrent.CompletionException.class,
                () -> coordinator.start(request(1024L)).toCompletableFuture().join());
        assertEquals(
                ReplayFailureCode.ADAPTER_ERROR,
                ((dev.voldechse.replayframework.api.failure.ReplayFailureException) failure.getCause()).code());

        router.accept(packet(RecordingSessionId.random()));
        assertTrue(coordinator.active(RecordingSessionId.random()).isEmpty());
    }

    @Test
    void queueOverflowFailsOnlyTheAffectedOverlappingSession() {
        TestRepository repository = new TestRepository();
        PacketRegistry registry = registry();
        AtomicReference<RecordingCoordinator> coordinatorRef = new AtomicReference<>();
        CaptureRouter router = new CaptureRouter(
                registry,
                failure -> coordinatorRef.get().onAdapterFailure(failure),
                (id, failure) -> coordinatorRef.get().onSinkFailure(id, failure));
        RecordingCoordinator coordinator = coordinator(
                router,
                registry,
                repository,
                recordingRequest -> CompletableFuture.completedFuture(resolved(request(1024L))),
                (session, reason) -> CompletableFuture.completedFuture(session));
        coordinatorRef.set(coordinator);

        RecordingSession small = coordinator.start(request(1L)).toCompletableFuture().join();
        RecordingSession large = coordinator.start(request(1024L)).toCompletableFuture().join();

        router.accept(packet(small.id(), new byte[] {1, 2}));
        router.accept(packet(large.id(), new byte[] {1, 2}));

        assertEquals(RecordingStatus.FAILED, small.status());
        assertEquals(ReplayFailureCode.QUEUE_OVERFLOW, small.failureCode().orElseThrow());
        assertEquals(RecordingStatus.RECORDING, large.status());
        assertEquals(1L, large.metrics().packetCount());
    }

    @Test
    void repeatedStopSharesOneFinalizationStage() {
        TestRepository repository = new TestRepository();
        PacketRegistry registry = registry();
        AtomicReference<RecordingCoordinator> coordinatorRef = new AtomicReference<>();
        AtomicInteger finalizations = new AtomicInteger();
        CaptureRouter router = new CaptureRouter(
                registry,
                failure -> coordinatorRef.get().onAdapterFailure(failure),
                (id, failure) -> coordinatorRef.get().onSinkFailure(id, failure));
        RecordingCoordinator coordinator = coordinator(
                router,
                registry,
                repository,
                recordingRequest -> CompletableFuture.completedFuture(resolved(request(1024L))),
                (session, reason) -> {
                    finalizations.incrementAndGet();
                    return CompletableFuture.completedFuture(session);
                });
        coordinatorRef.set(coordinator);

        RecordingSession session = coordinator.start(request(1024L)).toCompletableFuture().join();
        CompletionStage<RecordingSession> first = session.stop();
        CompletionStage<RecordingSession> second = session.stop();

        assertSame(first, second);
        // The writer seals the recording on its own thread before it is finalized.
        first.toCompletableFuture().orTimeout(10, java.util.concurrent.TimeUnit.SECONDS).join();
        assertEquals(1, finalizations.get());
        assertEquals(RecordingStatus.FINALIZING, session.status());
    }

    @Test
    void recordingTransitionFailureRemovesTheDiagnosticsEntry() {
        TestRepository repository = new TestRepository();
        repository.transitionResult = CompletableFuture.failedFuture(
                new IllegalStateException("transition"));
        PacketRegistry registry = registry();
        AtomicReference<RecordingCoordinator> coordinatorRef = new AtomicReference<>();
        CaptureRouter router = new CaptureRouter(
                registry,
                failure -> coordinatorRef.get().onAdapterFailure(failure),
                (id, failure) -> coordinatorRef.get().onSinkFailure(id, failure));
        ReplayDiagnostics diagnostics = new ReplayDiagnostics();
        RecordingCoordinator coordinator = coordinator(
                router,
                registry,
                repository,
                recordingRequest -> CompletableFuture.completedFuture(resolved(request(1024L))),
                (session, reason) -> CompletableFuture.completedFuture(session),
                diagnostics);
        coordinatorRef.set(coordinator);

        assertThrows(RuntimeException.class,
                () -> coordinator.start(request(1024L)).toCompletableFuture().join());

        assertEquals(0, diagnostics.retainedRecordingCount());
    }

    @Test
    void captureContextControlsChatPolicyWithoutPayloadHeuristics() {
        CapturePolicy policy = CapturePolicy.builder()
                .includeChat(false)
                .build();
        ResolvedRecordingScope scope = new ResolvedRecordingScope(
                RecordingScope.builder().build(),
                Set.of(),
                List.of(),
                policy,
                Set.of());
        CaptureBridge.CapturePacket chat = new CaptureBridge.CapturePacket(
                10L,
                1L,
                0,
                PacketPhase.PLAY,
                1,
                PacketPayload.copyOf(new byte[] {1}),
                new CaptureContext(
                        Optional.of(PacketDisposition.CONFIGURABLE),
                        Optional.empty(),
                        Optional.of("hello")));

        assertFalse(scope.accepts(chat));
    }

    private static RecordingCoordinator coordinator(
            CaptureRouter router,
            PacketRegistry registry,
            TestRepository repository,
            RecordingCoordinator.ScopeResolver scopeResolver,
            RecordingCoordinator.FinalizationHandler finalizationHandler) {
        return coordinator(router, registry, repository, scopeResolver, finalizationHandler,
                defaultCheckpointEncoder(repository));
    }

    private static RecordingCoordinator coordinator(
            CaptureRouter router,
            PacketRegistry registry,
            TestRepository repository,
            RecordingCoordinator.ScopeResolver scopeResolver,
            RecordingCoordinator.FinalizationHandler finalizationHandler,
            CheckpointEncoder checkpointEncoder) {
        return coordinator(router, registry, repository, scopeResolver, finalizationHandler,
                checkpointEncoder, new ReplayDiagnostics());
    }

    private static RecordingCoordinator coordinator(
            CaptureRouter router,
            PacketRegistry registry,
            TestRepository repository,
            RecordingCoordinator.ScopeResolver scopeResolver,
            RecordingCoordinator.FinalizationHandler finalizationHandler,
            ReplayDiagnostics diagnostics) {
        return coordinator(router, registry, repository, scopeResolver, finalizationHandler,
                defaultCheckpointEncoder(repository), diagnostics);
    }

    private static RecordingCoordinator coordinator(
            CaptureRouter router,
            PacketRegistry registry,
            TestRepository repository,
            RecordingCoordinator.ScopeResolver scopeResolver,
            RecordingCoordinator.FinalizationHandler finalizationHandler,
            CheckpointEncoder checkpointEncoder,
            ReplayDiagnostics diagnostics) {
        return coordinator(router, registry, repository, scopeResolver, finalizationHandler,
                checkpointEncoder, diagnostics, new dev.voldechse.replayframework.core.FakeSceneObservation());
    }

    private static RecordingCoordinator coordinator(
            CaptureRouter router,
            PacketRegistry registry,
            TestRepository repository,
            RecordingCoordinator.ScopeResolver scopeResolver,
            RecordingCoordinator.FinalizationHandler finalizationHandler,
            CheckpointEncoder checkpointEncoder,
            ReplayDiagnostics diagnostics,
            dev.voldechse.replayframework.adapter.SceneObservation observation) {
        return new RecordingCoordinator(
                adapter(registry, checkpointEncoder, observation),
                router,
                repository,
                scopeResolver,
                new RecordingCoordinator.RecordingTarget(
                        ReplayStorageBackend.LOCAL,
                        ReplayId::toString,
                        RecordingCoordinatorTest::staging),
                finalizationHandler,
                TestLeases.manager(),
                Runnable::run,
                event -> {
                },
                diagnostics,
                TestWorldDimensions.ANY);
    }

    private static CheckpointEncoder defaultCheckpointEncoder(TestRepository repository) {
        return request -> {
            repository.events.add("checkpoint");
            return CompletableFuture.completedFuture(CheckpointCaptures.first());
        };
    }

    /** A fresh staging directory per replay, so overlapping sessions never share files. */
    private static Path staging(ReplayId replayId) {
        try {
            return Files.createDirectories(STAGING.resolve(replayId.toString()));
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private static RecordingRequest request(long queueBytes) {
        return RecordingRequest.builder(DEFAULTS)
                .title("test")
                .description("description")
                .scope(RecordingScope.builder().build())
                .capturePolicy(CapturePolicy.builder().build())
                .budget(dev.voldechse.replayframework.api.recording.ReplayBudget.builder()
                        .maxSegmentBytes(64L)
                        .maxQueueBytes(queueBytes)
                        .build())
                .build();
    }

    private static ResolvedRecordingScope resolved(RecordingRequest request) {
        return new ResolvedRecordingScope(
                request.scope(),
                Set.of(),
                List.of(),
                request.capturePolicy(),
                request.participants());
    }

    private static CaptureBridge.CapturePacket packet(RecordingSessionId session) {
        return packet(session, new byte[] {1});
    }

    private static CaptureBridge.CapturePacket packet(RecordingSessionId session, byte[] payload) {
        return new CaptureBridge.CapturePacket(
                10L,
                1L,
                0,
                PacketPhase.PLAY,
                1,
                PacketPayload.copyOf(payload),
                new CaptureContext(
                        Optional.of(PacketDisposition.STATEFUL),
                        Optional.empty(),
                        Optional.empty()).observedBy(session.value()));
    }

    private static PacketRegistry registry() {
        return PacketRegistry.of(List.of(new PacketDescriptor(
                "play.clientbound.test_state",
                PacketPhase.PLAY,
                PacketDescriptor.Direction.CLIENTBOUND,
                1,
                PacketDisposition.STATEFUL,
                true,
                true,
                true,
                "test/state")));
    }

    private static ReplayAdapter adapter(PacketRegistry registry, CheckpointEncoder checkpointEncoder) {
        return adapter(registry, checkpointEncoder,
                new dev.voldechse.replayframework.core.FakeSceneObservation());
    }

    private static ReplayAdapter adapter(
            PacketRegistry registry,
            CheckpointEncoder checkpointEncoder,
            dev.voldechse.replayframework.adapter.SceneObservation observation) {
        AdapterDescriptor descriptor = new AdapterDescriptor(
                "paper-26.2-test", 0, 0, registry.fingerprint());
        CaptureBridge bridge = new CaptureBridge() {
            @Override
            public void install(PacketSink sink, FailureHandler failureHandler) {
            }

            @Override
            public void uninstall() {
            }

            @Override
            public boolean installed() {
                return false;
            }
        };
        return new ReplayAdapter() {
            @Override
            public dev.voldechse.replayframework.adapter.SceneObservation sceneObservation() {
                return observation;
            }

            @Override
            public AdapterDescriptor descriptor() {
                return descriptor;
            }

            @Override
            public PacketRegistry packetRegistry() {
                return registry;
            }

            @Override
            public CaptureBridge captureBridge() {
                return bridge;
            }

            @Override
            public CheckpointEncoder checkpointEncoder() {
                return checkpointEncoder;
            }

            @Override
            public PlaybackBridge openPlayback(Player player) {
                return null;
            }
        };
    }

    private static final class TestRepository implements dev.voldechse.replayframework.core.port.ReplayRepository {
        private final List<String> events = new ArrayList<>();
        private ReplayId replayId;
        private CompletableFuture<dev.voldechse.replayframework.core.port.ReplayRepository.ReplayRow>
                transitionResult = CompletableFuture.completedFuture(null);
        private final AtomicReference<ReplayFailureCode> failureCode = new AtomicReference<>();

        @Override
        public CompletionStage<ReplayRow> create(ReplayCreate command) {
            replayId = command.replayId();
            events.add("create");
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public CompletionStage<Optional<ReplayRow>> find(ReplayId replayId) {
            return CompletableFuture.completedFuture(Optional.empty());
        }

        @Override
        public CompletionStage<java.util.List<String>> metadataValues(
                net.kyori.adventure.key.Key key, int limit) {
            throw new UnsupportedOperationException();
        }

        @Override
        public CompletionStage<ReplayPage<ReplayRow>> page(ReplayQuery query) {
            return CompletableFuture.completedFuture(new ReplayPage<>(List.of(), Optional.empty()));
        }

        @Override
        public CompletionStage<ReplayRow> transition(ReplayTransition command) {
            if (command.nextStatus() == RecordingStatus.FAILED) {
                failureCode.set(command.failure().orElseThrow().code());
            }
            events.add(command.nextStatus() == RecordingStatus.RECORDING
                    ? "transition"
                    : "failure");
            return transitionResult;
        }

        @Override
        public CompletionStage<Void> delete(ReplayId replayId) {
            return CompletableFuture.completedFuture(null);
        }
    }
}
