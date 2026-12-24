package dev.voldechse.replayframework.core.recording.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.AdapterDescriptor;
import dev.voldechse.replayframework.adapter.ReplayAdapter;
import dev.voldechse.replayframework.adapter.capture.CaptureBridge;
import dev.voldechse.replayframework.adapter.capture.CapturePoint;
import dev.voldechse.replayframework.adapter.capture.CapturedPacket;
import dev.voldechse.replayframework.adapter.capture.Coverage;
import dev.voldechse.replayframework.adapter.capture.SceneObservation;
import dev.voldechse.replayframework.adapter.capture.TestEvents;
import dev.voldechse.replayframework.adapter.capture.TrackTarget;
import dev.voldechse.replayframework.adapter.checkpoint.BarrierCheckpointRequest;
import dev.voldechse.replayframework.adapter.checkpoint.BarrierCheckpointResult;
import dev.voldechse.replayframework.adapter.checkpoint.CheckpointEncoder;
import dev.voldechse.replayframework.adapter.checkpoint.CheckpointTask;
import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.packet.PacketDisposition;
import dev.voldechse.replayframework.adapter.packet.PacketRegistry;
import dev.voldechse.replayframework.adapter.replay.ReplayPackets;
import dev.voldechse.replayframework.adapter.replay.StubReplayPackets;
import dev.voldechse.replayframework.api.ReplayDefaults;
import dev.voldechse.replayframework.api.event.ReplayEventPublisher;
import dev.voldechse.replayframework.api.failure.ReplayFailureCode;
import dev.voldechse.replayframework.api.id.RecordingSessionId;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.playback.PlaybackBufferOptions;
import dev.voldechse.replayframework.api.recording.CapturePolicy;
import dev.voldechse.replayframework.api.recording.MarkResult;
import dev.voldechse.replayframework.api.recording.RecordingFailedException;
import dev.voldechse.replayframework.api.recording.RecordingOptions;
import dev.voldechse.replayframework.api.recording.RecordingRequest;
import dev.voldechse.replayframework.api.recording.RecordingScope;
import dev.voldechse.replayframework.api.recording.RecordingSession;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.api.recording.ReplayBudget;
import dev.voldechse.replayframework.api.recording.ReplayCompletionReason;
import dev.voldechse.replayframework.api.replay.content.MissingEntry;
import dev.voldechse.replayframework.core.capture.CaptureRouter;
import dev.voldechse.replayframework.core.diagnostics.ReplayDiagnostics;
import dev.voldechse.replayframework.core.diagnostics.ServerProbe;
import dev.voldechse.replayframework.core.recording.track.TestWorldDimensions;
import dev.voldechse.replayframework.core.recording.writer.CheckpointCaptures;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.PacketPhase;
import dev.voldechse.replayframework.format.manifest.PayloadNumbers;
import dev.voldechse.replayframework.format.track.subject.TrackSubject;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

final class RecordingCoordinatorTest {

    private static final ReplayDefaults DEFAULTS = new ReplayDefaults(
            ReplayBudget.builder().maxSegmentBytes(64L).build(),
            RecordingOptions.defaults(),
            PlaybackBufferOptions.builder().build());

    private static final Path STAGING = createStagingRoot();

    /** The time of {@link #packet}, counted from the first checkpoint. */
    private static final Duration CHECKPOINT_INTERVAL = Duration.ofNanos(10L);

    private static Path createStagingRoot() {
        try {
            Path root = Files.createTempDirectory("recording-coordinator-test");
            root.toFile().deleteOnExit();
            return root;
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    /** The catalog names the time of position zero, so it can only say RECORDING once that is known. */
    @Test
    void aRecordingBeginsWithItsFirstCheckpoint() {
        TestRepository repository = new TestRepository();
        CompletableFuture<Void> pendingTransition = new CompletableFuture<>();
        repository.beforeRecording = pendingTransition::join;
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
                    return resolved(request(1024L));
                },
                (session, reason) -> { });
        coordinatorRef.set(coordinator);

        CompletionStage<? extends RecordingSession> start = coordinator.start(request(1024L));
        repository.transitionAsked.acquireUninterruptibly();
        assertFalse(start.toCompletableFuture().isDone());
        assertEquals(RecordingStatus.INITIALIZING, repository.row().status());
        router.accept(packet(RecordingSessionId.random()));

        pendingTransition.complete(null);

        RecordingSession session = start.toCompletableFuture().join();
        assertEquals(RecordingStatus.RECORDING, session.status());
        assertEquals(0L, session.metrics().packetCount());
        router.accept(packet(session.id()));
        assertEquals(1L, session.metrics().packetCount());
        assertEquals(List.of("create", "scope", "checkpoint", "transition"), repository.events);
        assertEquals(RecordingStatus.RECORDING, repository.row().status());
    }

    @Test
    void aCheckpointAsksForTheSubjectsWhenItOpensAndNotWhenItIsRequested() {
        TestRepository repository = new TestRepository();
        PacketRegistry registry = registry();
        AtomicReference<RecordingCoordinator> coordinatorRef = new AtomicReference<>();
        CaptureRouter router = new CaptureRouter(
                registry,
                failure -> coordinatorRef.get().onAdapterFailure(failure),
                (id, failure) -> coordinatorRef.get().onSinkFailure(id, failure));
        TrackSubject subject = TrackSubject.player(UUID.randomUUID());
        AtomicReference<Set<TrackSubject>> kept = new AtomicReference<>(Set.of());
        AtomicReference<Set<TrackSubject>> asked = new AtomicReference<>();
        CheckpointEncoder encoder = request -> {
            // The subject enters after the request was made and before the checkpoint opens.
            kept.set(Set.of(subject));
            for (CheckpointTask task : request.tasks()) {
                if (task instanceof CheckpointTask.Subjects subjects) {
                    asked.set(subjects.kept().get());
                }
            }
            return CompletableFuture.completedFuture(CheckpointCaptures.first());
        };
        SceneObservation observation = request -> new SceneObservation.Watch() {
            @Override
            public Coverage coverage() {
                return Coverage.NOTHING;
            }

            @Override
            public Set<TrackSubject> subjects() {
                return kept.get();
            }

            @Override
            public void close() {
            }
        };
        RecordingCoordinator coordinator = coordinator(
                router,
                registry,
                repository,
                recordingRequest -> resolved(request(1024L)),
                (session, reason) -> { },
                encoder,
                new ReplayDiagnostics(),
                observation);
        coordinatorRef.set(coordinator);

        RecordingSession session = coordinator.start(request(1024L))
                .toCompletableFuture().orTimeout(5, TimeUnit.SECONDS).join();

        assertEquals(Set.of(subject), asked.get());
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
                recordingRequest -> resolved(request(1024L)),
                (session, reason) -> { },
                request -> CompletableFuture.failedFuture(new IllegalStateException("checkpoint")));
        coordinatorRef.set(coordinator);

        CompletionException failure = assertThrows(
                CompletionException.class,
                () -> coordinator.start(request(1024L)).toCompletableFuture().join());
        assertEquals(
                ReplayFailureCode.ADAPTER_ERROR,
                ((dev.voldechse.replayframework.api.failure.ReplayFailureException) failure.getCause()).code());

        assertEquals(RecordingStatus.FAILED, repository.row().status());
        assertEquals(ReplayFailureCode.ADAPTER_ERROR, repository.row().failureCode().orElseThrow());
        router.accept(packet(RecordingSessionId.random()));
        assertTrue(coordinator.active(RecordingSessionId.random()).isEmpty());
    }

    @Test
    void aRecordingThatFailsWhileItWaitsForItsFirstCheckpointFailsTheStart() {
        TestRepository repository = new TestRepository();
        PacketRegistry registry = registry();
        AtomicReference<RecordingCoordinator> coordinatorRef = new AtomicReference<>();
        CaptureRouter router = new CaptureRouter(
                registry,
                failure -> coordinatorRef.get().onAdapterFailure(failure),
                (id, failure) -> coordinatorRef.get().onSinkFailure(id, failure));
        Semaphore checkpointAsked = new Semaphore(0);
        RecordingCoordinator coordinator = coordinator(
                router,
                registry,
                repository,
                recordingRequest -> resolved(request(1024L)),
                (session, reason) -> { },
                request -> {
                    checkpointAsked.release();
                    return new CompletableFuture<>();
                });
        coordinatorRef.set(coordinator);
        CompletionStage<? extends RecordingSession> start = coordinator.start(request(1024L));
        checkpointAsked.acquireUninterruptibly();

        coordinator.onAdapterFailure(new IllegalStateException("the hook is gone"));

        CompletionException failure = assertThrows(
                CompletionException.class,
                () -> start.toCompletableFuture().orTimeout(5, TimeUnit.SECONDS).join());
        assertEquals(ReplayFailureCode.ADAPTER_ERROR,
                assertInstanceOf(RecordingFailedException.class, failure.getCause()).code());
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
                recordingRequest -> resolved(request(1024L)),
                (session, reason) -> { });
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
                recordingRequest -> resolved(request(1024L)),
                (session, reason) -> finalizations.incrementAndGet());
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
    void aLimitThatFallsOnACheckpointEndsTheRecordingCleanly() {
        AtomicReference<ReplayCompletionReason> reason = new AtomicReference<>();
        CompletableFuture<DefaultRecordingSession> sealed = new CompletableFuture<>();
        Running running = running(
                ReplayBudget.builder().maxSegmentBytes(64L).maxQueueBytes(1024L).maxDuration(CHECKPOINT_INTERVAL),
                request -> CompletableFuture.completedFuture(CheckpointCaptures.first()),
                (session, completionReason) -> {
                    reason.set(completionReason);
                    sealed.complete(session);
                });
        RecordingSession session = running.session();

        running.router().accept(packet(session.id()));

        assertSame(session, sealed.orTimeout(10, TimeUnit.SECONDS).join());
        assertEquals(ReplayCompletionReason.DURATION_LIMIT, reason.get());
        assertEquals(1L, session.metrics().checkpointCount(), "none begins after the end");
        assertEquals(Optional.empty(), session.failureCode());
    }

    @Test
    void aCheckpointThatIsStillRunningWhenTheRecordingStopsIsLeftOut() {
        CompletableFuture<BarrierCheckpointRequest> asked = new CompletableFuture<>();
        CompletableFuture<BarrierCheckpointResult> capture = new CompletableFuture<>();
        AtomicInteger captures = new AtomicInteger();
        Running running = running(
                ReplayBudget.builder().maxSegmentBytes(64L).maxQueueBytes(1024L),
                request -> {
                    if (captures.getAndIncrement() == 0) {
                        return CompletableFuture.completedFuture(CheckpointCaptures.first());
                    }
                    asked.complete(request);
                    return capture;
                },
                (session, reason) -> { });
        RecordingSession session = running.session();
        running.router().accept(packet(session.id()));
        BarrierCheckpointRequest request = asked.orTimeout(10, TimeUnit.SECONDS).join();

        CompletionStage<RecordingSession> stopped = session.stop();
        // The server thread opens the checkpoint only now, and asks what it has to hold.
        try {
            request.tasks().stream()
                    .filter(CheckpointTask.Subjects.class::isInstance)
                    .forEach(task -> ((CheckpointTask.Subjects) task).kept().get());
            CapturePoint now = new CapturePoint(System.nanoTime(), 2L, 0);
            capture.complete(new BarrierCheckpointResult(now, now, List.of()));
        } catch (RuntimeException failure) {
            capture.completeExceptionally(failure);
        }

        stopped.toCompletableFuture().orTimeout(10, TimeUnit.SECONDS).join();
        assertEquals(Optional.empty(), session.failureCode());
        assertEquals(1L, session.metrics().checkpointCount());
        assertEquals(1L, session.metrics().packetCount());
    }

    @Test
    void aMarkerSetRightBeforeTheStopLiesWithinTheRecording() {
        CapturePoint now = new CapturePoint(System.nanoTime(), 1L, 0);
        RecordingSession session = running(
                ReplayBudget.builder().maxSegmentBytes(64L).maxQueueBytes(1024L),
                request -> CompletableFuture.completedFuture(new BarrierCheckpointResult(now, now, List.of())),
                (ended, reason) -> { }).session();

        assertEquals(MarkResult.KEPT, session.mark());
        session.stop().toCompletableFuture().orTimeout(10, TimeUnit.SECONDS).join();

        Duration marked = ((DefaultRecordingSession) session).markers().getFirst().at();
        Duration end = session.metrics().duration();
        assertTrue(marked.isPositive() && marked.compareTo(end) <= 0, "marked at " + marked + ", ended at " + end);
        assertEquals(MarkResult.NOT_RECORDING, session.mark());
    }

    @Test
    void positionZeroIsTheTimeOfTheFirstCheckpointAndNotOfTheRequest() throws Exception {
        TestRepository repository = new TestRepository();
        PacketRegistry registry = registry();
        AtomicReference<RecordingCoordinator> coordinatorRef = new AtomicReference<>();
        CaptureRouter router = new CaptureRouter(
                registry,
                failure -> coordinatorRef.get().onAdapterFailure(failure),
                (id, failure) -> coordinatorRef.get().onSinkFailure(id, failure));
        CompletableFuture<BarrierCheckpointResult> checkpoint = new CompletableFuture<>();
        Semaphore checkpointAsked = new Semaphore(0);
        List<ReplayEventPublisher.ReplayEvent> events = Collections.synchronizedList(new ArrayList<>());
        RecordingCoordinator coordinator = new RecordingCoordinator(
                adapter(registry, request -> {
                    checkpointAsked.release();
                    return checkpoint;
                }),
                router, repository, request -> resolved(request(1024L)), RecordingCoordinatorTest::staging,
                (session, reason) -> { }, TestLeases.manager(), Thread::startVirtualThread, events::add,
                new ReplayDiagnostics(), ServerProbe.NONE, TestWorldDimensions.ANY);
        coordinatorRef.set(coordinator);
        CompletionStage<? extends RecordingSession> start = coordinator.start(request(1024L));
        checkpointAsked.acquireUninterruptibly();
        assertEquals(List.of(), events, "nobody hears that it records before it does");
        Thread.sleep(150L);

        Instant before = Instant.now();
        long closing = System.nanoTime();
        Thread.sleep(80L);
        checkpoint.complete(CheckpointCaptures.closingAt(closing));
        start.toCompletableFuture().orTimeout(5, TimeUnit.SECONDS).join();

        long offMillis = Math.abs(Duration.between(before, repository.row().startedAt().orElseThrow()).toMillis());
        assertTrue(offMillis < 40L, "off by " + offMillis + " ms");
        assertEquals(RecordingStatus.RECORDING,
                assertInstanceOf(ReplayEventPublisher.RecordingStatusChanged.class, events.getFirst()).current());
    }

    @Test
    void everyChangeOfTheStatusIsPublished() {
        List<ReplayEventPublisher.ReplayEvent> events = Collections.synchronizedList(new ArrayList<>());
        RecordingCoordinator coordinator = publishing(
                events, CompletableFuture.completedFuture(CheckpointCaptures.first()), new Semaphore(0),
                (session, reason) -> session.markAvailable());

        RecordingSession session = coordinator.start(request(1024L))
                .toCompletableFuture().orTimeout(5, TimeUnit.SECONDS).join();
        session.stop().toCompletableFuture().orTimeout(5, TimeUnit.SECONDS).join();

        assertEquals(
                List.of(RecordingStatus.RECORDING, RecordingStatus.FINALIZING, RecordingStatus.AVAILABLE),
                published(events));
        assertEquals(List.of(session.completion().toCompletableFuture().join()), completed(events));
    }

    /** The second failure is one that the catalog could not record either. */
    @Test
    void aRecordingThatCannotBePublishedIsReportedAsCompleted() {
        RecordingCoordinator.FinalizationHandler fails = (session, reason) ->
                session.markFinalizerFailed(ReplayFailureCode.STORAGE_ERROR, "the store is full");
        RecordingCoordinator.FinalizationHandler failsAndThrows = (session, reason) -> {
            fails.finalize(session, reason);
            throw new IllegalStateException("the catalog is gone");
        };
        for (RecordingCoordinator.FinalizationHandler handler : List.of(fails, failsAndThrows)) {
            List<ReplayEventPublisher.ReplayEvent> events = Collections.synchronizedList(new ArrayList<>());
            RecordingCoordinator coordinator = publishing(
                    events, CompletableFuture.completedFuture(CheckpointCaptures.first()), new Semaphore(0), handler);

            RecordingSession session = coordinator.start(request(1024L))
                    .toCompletableFuture().orTimeout(5, TimeUnit.SECONDS).join();
            session.stop().handle((result, failure) -> null)
                    .toCompletableFuture().orTimeout(5, TimeUnit.SECONDS).join();

            assertEquals(
                    List.of(RecordingStatus.RECORDING, RecordingStatus.FINALIZING, RecordingStatus.FAILED),
                    published(events));
            ReplayEventPublisher.RecordingCompleted completed = completed(events).getFirst();
            assertEquals(List.of(session.completion().toCompletableFuture().join()), completed(events));
            assertEquals(Optional.of(ReplayFailureCode.STORAGE_ERROR), completed.failureCode());
        }
    }

    @Test
    void aRecordingThatIsStoppedBeforeItBeganIsPublishedInOrder() {
        List<ReplayEventPublisher.ReplayEvent> events = Collections.synchronizedList(new ArrayList<>());
        CompletableFuture<BarrierCheckpointResult> checkpoint = new CompletableFuture<>();
        Semaphore checkpointAsked = new Semaphore(0);
        RecordingCoordinator coordinator = publishing(
                events, checkpoint, checkpointAsked, (session, reason) -> session.markAvailable());
        coordinator.start(request(1024L));
        checkpointAsked.acquireUninterruptibly();

        CompletionStage<Void> stopped = coordinator.stopForServer();
        assertEquals(List.of(), published(events), "nobody hears of the end before the beginning");
        checkpoint.complete(CheckpointCaptures.first());
        stopped.toCompletableFuture().orTimeout(5, TimeUnit.SECONDS).join();

        assertEquals(
                List.of(RecordingStatus.RECORDING, RecordingStatus.FINALIZING, RecordingStatus.AVAILABLE),
                published(events));
    }

    /** A coordinator that keeps the events it publishes. */
    private static RecordingCoordinator publishing(
            List<ReplayEventPublisher.ReplayEvent> events,
            CompletableFuture<BarrierCheckpointResult> checkpoint,
            Semaphore checkpointAsked,
            RecordingCoordinator.FinalizationHandler finalizationHandler) {
        PacketRegistry registry = registry();
        AtomicReference<RecordingCoordinator> coordinatorRef = new AtomicReference<>();
        CaptureRouter router = new CaptureRouter(
                registry,
                failure -> coordinatorRef.get().onAdapterFailure(failure),
                (id, failure) -> coordinatorRef.get().onSinkFailure(id, failure));
        RecordingCoordinator coordinator = new RecordingCoordinator(
                adapter(registry, request -> {
                    checkpointAsked.release();
                    return checkpoint;
                }),
                router, new TestRepository(), request -> resolved(request(1024L)), RecordingCoordinatorTest::staging,
                finalizationHandler, TestLeases.manager(), Thread::startVirtualThread,
                events::add, new ReplayDiagnostics(), ServerProbe.NONE, TestWorldDimensions.ANY);
        coordinatorRef.set(coordinator);
        return coordinator;
    }

    /** The statuses a recording changed to, in the order they were published. */
    private static List<RecordingStatus> published(List<ReplayEventPublisher.ReplayEvent> events) {
        return List.copyOf(events).stream()
                .filter(ReplayEventPublisher.RecordingStatusChanged.class::isInstance)
                .map(event -> ((ReplayEventPublisher.RecordingStatusChanged) event).current())
                .toList();
    }

    private static List<ReplayEventPublisher.RecordingCompleted> completed(
            List<ReplayEventPublisher.ReplayEvent> events) {
        return List.copyOf(events).stream()
                .filter(ReplayEventPublisher.RecordingCompleted.class::isInstance)
                .map(ReplayEventPublisher.RecordingCompleted.class::cast)
                .toList();
    }

    @Test
    void recordingTransitionFailureRemovesTheDiagnosticsEntry() throws Exception {
        TestRepository repository = new TestRepository();
        repository.beforeRecording = () -> {
            throw new IllegalStateException("transition");
        };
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
                recordingRequest -> resolved(request(1024L)),
                (session, reason) -> { },
                diagnostics);
        coordinatorRef.set(coordinator);

        CompletionException failure = assertThrows(CompletionException.class,
                () -> coordinator.start(request(1024L)).toCompletableFuture().join());

        assertEquals(ReplayFailureCode.DATABASE_ERROR,
                assertInstanceOf(RecordingFailedException.class, failure.getCause()).code());
        assertEquals(RecordingStatus.FAILED, repository.row().status());
        // The writer clears up after the caller heard of the failure.
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (diagnostics.retainedRecordingCount() != 0 && System.nanoTime() < deadline) {
            Thread.sleep(2L);
        }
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
                policy);
        CapturedPacket chat = new CapturedPacket(
                new CapturePoint(10L, 1L, 0), TestEvents.OBSERVATION, new TrackTarget.Global(),
                PacketDisposition.CONFIGURABLE, Optional.of("hello"), 1, PacketPayload.copyOf(new byte[] {1}));

        assertFalse(scope.accepts(chat));
    }

    /** A recording past its first checkpoint, whose next one is due with the first packet. */
    private record Running(CaptureRouter router, RecordingSession session) {
    }

    private static Running running(
            ReplayBudget.Builder budget,
            CheckpointEncoder encoder,
            RecordingCoordinator.FinalizationHandler finalizationHandler) {
        PacketRegistry registry = registry();
        AtomicReference<RecordingCoordinator> coordinatorRef = new AtomicReference<>();
        CaptureRouter router = new CaptureRouter(
                registry,
                failure -> coordinatorRef.get().onAdapterFailure(failure),
                (id, failure) -> coordinatorRef.get().onSinkFailure(id, failure));
        RecordingCoordinator coordinator = coordinator(
                router, registry, new TestRepository(), request -> resolved(request), finalizationHandler, encoder);
        coordinatorRef.set(coordinator);
        RecordingRequest request = RecordingRequest.builder(DEFAULTS)
                .title("test")
                .scope(RecordingScope.builder().build())
                .budget(budget.build())
                .options(RecordingOptions.builder().checkpointInterval(CHECKPOINT_INTERVAL).build())
                .build();
        return new Running(router, coordinator.start(request)
                .toCompletableFuture().orTimeout(10, TimeUnit.SECONDS).join());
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
            SceneObservation observation) {
        return new RecordingCoordinator(
                adapter(registry, checkpointEncoder, observation),
                router,
                repository,
                scopeResolver,
                RecordingCoordinatorTest::staging,
                finalizationHandler,
                TestLeases.manager(),
                Thread::startVirtualThread,
                event -> {
                },
                diagnostics,
                ServerProbe.NONE,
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
                request.capturePolicy());
    }

    private static CapturedPacket packet(RecordingSessionId session) {
        return packet(session, new byte[] {1});
    }

    private static CapturedPacket packet(RecordingSessionId session, byte[] payload) {
        return new CapturedPacket(
                new CapturePoint(10L, 1L, 0), session.value(), new TrackTarget.Global(),
                PacketDisposition.STATEFUL, Optional.empty(), 1, PacketPayload.copyOf(payload));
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
                true)));
    }

    private static ReplayAdapter adapter(PacketRegistry registry, CheckpointEncoder checkpointEncoder) {
        return adapter(registry, checkpointEncoder,
                new dev.voldechse.replayframework.core.FakeSceneObservation());
    }

    private static ReplayAdapter adapter(
            PacketRegistry registry,
            CheckpointEncoder checkpointEncoder,
            SceneObservation observation) {
        AdapterDescriptor descriptor = new AdapterDescriptor(
                "paper-26.2-test", 0, 0, StubReplayPackets.NO_NUMBERS);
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
            public SceneObservation sceneObservation() {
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
            public ReplayPackets read(PayloadNumbers numbers, Consumer<MissingEntry> missing) {
                throw new AssertionError("a recording must not read a replay");
            }
        };
    }

    /** A catalog that writes its use down and lets a test hold the start of a recording. */
    private static final class TestRepository extends TestCatalog {
        private final List<String> events = Collections.synchronizedList(new ArrayList<>());
        private final Semaphore transitionAsked = new Semaphore(0);
        private Runnable beforeRecording = () -> {
        };

        @Override
        public ReplayRow create(ReplayCreate command) {
            events.add("create");
            return super.create(command);
        }

        @Override
        public ReplayRow transition(ReplayTransition command) {
            if (command.nextStatus() == RecordingStatus.RECORDING) {
                events.add("transition");
                transitionAsked.release();
                beforeRecording.run();
            }
            return super.transition(command);
        }
    }
}
