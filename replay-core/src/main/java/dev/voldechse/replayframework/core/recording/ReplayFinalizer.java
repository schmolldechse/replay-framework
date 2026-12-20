package dev.voldechse.replayframework.core.recording;

import dev.voldechse.replayframework.api.failure.FeatureUnavailableException;
import dev.voldechse.replayframework.api.replay.ReplayNotFoundException;
import dev.voldechse.replayframework.api.replay.ReplayStateException;
import dev.voldechse.replayframework.adapter.AdapterDescriptor;
import dev.voldechse.replayframework.adapter.ReplayAdapter;
import dev.voldechse.replayframework.api.diagnostics.RecordingIncidents;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.marker.Marker;
import dev.voldechse.replayframework.api.recording.RecordingSession;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.api.recording.ReplayCompletionReason;
import dev.voldechse.replayframework.api.failure.ReplayFailureCode;
import dev.voldechse.replayframework.core.artifact.ReplayArtifactPublisher;
import dev.voldechse.replayframework.core.diagnostics.ReplayDiagnostics;
import dev.voldechse.replayframework.core.port.ReplayRepository;
import dev.voldechse.replayframework.format.ReplayFeatures;
import dev.voldechse.replayframework.format.diagnostics.RecordingDiagnostics;
import dev.voldechse.replayframework.format.index.ReplayIndex;
import dev.voldechse.replayframework.format.index.ReplayIndexReader;
import dev.voldechse.replayframework.format.index.ReplayIndexWriter;
import dev.voldechse.replayframework.format.index.SeekPoint;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.manifest.ReplayManifestCodec;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Publishes one sealed recording and owns its terminal catalog transition.
 *
 * <p>Publication reads only the {@link SealedRecording seal} in the workspace,
 * so the first attempt, every retry and the continuation after a restart are
 * the same path. A failing infrastructure call (storage, database) does not
 * fail the recording: the attempt is repeated with a growing delay until the
 * retry window ends. Only data that cannot be used ends in {@code FAILED}
 * at once.</p>
 */
final class ReplayFinalizer implements RecordingCoordinator.FinalizationHandler, RecordingResumption {
    private static final System.Logger LOGGER =
            System.getLogger(ReplayFinalizer.class.getName());
    private static final Duration RETRY_BASE = Duration.ofSeconds(5);
    private static final Duration RETRY_MAX = Duration.ofMinutes(5);

    private final ReplayRepository replayRepository;
    private final MarkerWriter markerWriter;
    private final ReplayArtifactPublisher artifactPublisher;
    private final ReplayIndexWriter indexWriter;
    private final ReplayIndexReader indexReader = new ReplayIndexReader();
    private final ReplayManifestCodec manifestCodec = new ReplayManifestCodec();
    private final ReplayAdapter adapter;
    private final RecordingLeaseManager leaseManager;
    private final Executor executor;
    private final Clock clock;
    private final Consumer<Path> workspaceCleanup;
    private final Duration retryWindow;
    private final Duration retryBase;
    private final ConcurrentHashMap<ReplayId, Job> jobs = new ConcurrentHashMap<>();
    /** Recordings whose markers are being stored right now or wait for their next attempt. */
    private final java.util.Set<ReplayId> storingMarkers = ConcurrentHashMap.newKeySet();
    private volatile boolean suspended;
    private volatile ReplayDiagnostics diagnostics = new ReplayDiagnostics();

    ReplayFinalizer(
            ReplayRepository replayRepository,
            ReplayArtifactPublisher artifactPublisher,
            ReplayIndexWriter indexWriter,
            ReplayAdapter adapter,
            RecordingLeaseManager leaseManager,
            MarkerWriter markerWriter,
            Executor executor,
            Clock clock,
            Consumer<Path> workspaceCleanup,
            Duration retryWindow) {
        this(replayRepository, artifactPublisher, indexWriter, adapter, leaseManager, markerWriter,
                executor, clock, workspaceCleanup, retryWindow, RETRY_BASE);
    }

    ReplayFinalizer(
            ReplayRepository replayRepository,
            ReplayArtifactPublisher artifactPublisher,
            ReplayIndexWriter indexWriter,
            ReplayAdapter adapter,
            RecordingLeaseManager leaseManager,
            MarkerWriter markerWriter,
            Executor executor,
            Clock clock,
            Consumer<Path> workspaceCleanup,
            Duration retryWindow,
            Duration retryBase) {
        this.markerWriter = Objects.requireNonNull(markerWriter, "markerWriter");
        this.replayRepository = Objects.requireNonNull(replayRepository, "replayRepository");
        this.artifactPublisher = Objects.requireNonNull(artifactPublisher, "artifactPublisher");
        this.indexWriter = Objects.requireNonNull(indexWriter, "indexWriter");
        this.adapter = Objects.requireNonNull(adapter, "adapter");
        this.leaseManager = Objects.requireNonNull(leaseManager, "leaseManager");
        this.executor = Objects.requireNonNull(executor, "executor");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.workspaceCleanup = Objects.requireNonNull(workspaceCleanup, "workspaceCleanup");
        this.retryWindow = Objects.requireNonNull(retryWindow, "retryWindow");
        this.retryBase = Objects.requireNonNull(retryBase, "retryBase");
    }

    /** Counts retries in the runtime's diagnostics; set once while the runtime is assembled. */
    void reportTo(ReplayDiagnostics diagnostics) {
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
    }

    /**
     * Stops further attempts. Jobs that are still publishing keep their
     * catalog row and their workspace; the next start continues them.
     */
    @Override
    public void suspend() {
        suspended = true;
    }

    /**
     * Stores the markers of a running recording, so that they survive a crash
     * of the server. Markers set while a write is under way are stored by the
     * next one; publication writes the sealed markers once more.
     */
    @Override
    public void markersChanged(DefaultRecordingSession session) {
        if (!suspended && storingMarkers.add(session.replayId())) {
            try {
                executor.execute(() -> storeMarkers(session));
            } catch (Throwable rejected) {
                storingMarkers.remove(session.replayId());
            }
        }
    }

    private void storeMarkers(DefaultRecordingSession session) {
        ReplayId replayId = session.replayId();
        List<Marker> markers = session.markers();
        CompletionStage<Void> write;
        try {
            write = Objects.requireNonNull(markerWriter.write(replayId, markers), "marker write result");
        } catch (Throwable failure) {
            write = CompletableFuture.failedFuture(failure);
        }
        write.whenCompleteAsync((ignored, failure) -> {
            if (failure == null) {
                storingMarkers.remove(replayId);
                if (session.markers().size() > markers.size()) {
                    markersChanged(session);
                }
                return;
            }
            LOGGER.log(System.Logger.Level.WARNING,
                    "could not store the markers of recording " + replayId + ", trying again",
                    unwrap(failure));
            diagnostics.recordingIncident(
                    RecordingIncidents.Kind.MARKER_WRITE_RETRY, replayId, unwrap(failure));
            CompletableFuture.delayedExecutor(retryBase.toMillis(), TimeUnit.MILLISECONDS, executor)
                    .execute(() -> {
                        storingMarkers.remove(replayId);
                        // A sealed recording carries its markers to publication.
                        if (session.status() == RecordingStatus.RECORDING) {
                            markersChanged(session);
                        }
                    });
        }, executor);
    }

    @Override
    public CompletionStage<RecordingSession> finalize(
            DefaultRecordingSession session,
            ReplayCompletionReason reason) {
        Objects.requireNonNull(session, "session");
        Objects.requireNonNull(reason, "reason");
        if (session.status() == RecordingStatus.AVAILABLE
                || session.status() == RecordingStatus.FAILED) {
            return CompletableFuture.completedFuture(session);
        }

        CompletableFuture<RecordingSession> created = new CompletableFuture<>();
        Job job = new Job(session.replayId(), Optional.of(session), created);
        Job existing = jobs.putIfAbsent(session.replayId(), job);
        if (existing != null) {
            return existing.result;
        }
        try {
            executor.execute(() -> seal(job, reason));
        } catch (Throwable failure) {
            jobs.remove(job.replayId, job);
            terminal(job, ReplayFailureCode.INTERNAL_ERROR, "finalizer scheduling", failure);
        }
        return created;
    }

    /**
     * Continues the publication of a recording whose server stopped after it
     * sealed: the workspace has a seal and the catalog row is still active.
     *
     * @return completes when the replay is published or failed; empty when
     *     there is nothing to continue
     */
    @Override
    public CompletionStage<Boolean> resume(ReplayId replayId, Path workspace) {
        if (!SealedRecording.exists(workspace)) {
            return CompletableFuture.completedFuture(false);
        }
        CompletableFuture<RecordingSession> result = new CompletableFuture<>();
        Job job = new Job(replayId, Optional.empty(), result);
        if (jobs.putIfAbsent(replayId, job) != null) {
            return CompletableFuture.completedFuture(false);
        }
        final CompletionStage<Optional<ReplayRepository.ReplayRow>> rowStage;
        try {
            rowStage = Objects.requireNonNull(replayRepository.find(replayId), "find result");
        } catch (Throwable failure) {
            jobs.remove(replayId, job);
            return CompletableFuture.failedFuture(failure);
        }
        return rowStage.thenCompose(row -> {
            RecordingStatus status = row.map(ReplayRepository.ReplayRow::status).orElse(null);
            if (status != RecordingStatus.RECORDING && status != RecordingStatus.FINALIZING) {
                jobs.remove(replayId, job);
                return CompletableFuture.completedFuture(false);
            }
            return leaseManager.acquire(replayId, (id, cause) ->
                            LOGGER.log(System.Logger.Level.WARNING,
                                    "lease of resumed publication " + id + " lost", cause))
                    .handle((lease, failure) -> {
                        if (failure != null) {
                            jobs.remove(replayId, job);
                            throw new CompletionException(failure);
                        }
                        try {
                            executor.execute(() -> load(job, workspace, Optional.empty()));
                        } catch (Throwable rejected) {
                            jobs.remove(replayId, job);
                            throw new CompletionException(rejected);
                        }
                        return true;
                    });
        });
    }

    private void seal(Job job, ReplayCompletionReason reason) {
        DefaultRecordingSession session = job.session.orElseThrow();
        if (session.status() != RecordingStatus.FINALIZING) {
            terminal(job, ReplayFailureCode.INTERNAL_ERROR, "finalizer session state",
                    new IllegalStateException("finalizer requires FINALIZING, got " + session.status()));
            return;
        }
        Optional<RecordingSegmentAppender.RecordingArtifacts> sealed = session.sealedArtifacts();
        if (sealed.isEmpty()) {
            terminal(job, ReplayFailureCode.CORRUPT_DATA,
                    "sealed recording artifacts", new IllegalStateException("artifacts are missing"));
            return;
        }
        RecordingSegmentAppender.RecordingArtifacts artifacts = sealed.orElseThrow();
        if (artifacts.completionReason().isPresent()
                && artifacts.completionReason().orElseThrow() != reason) {
            terminal(job, ReplayFailureCode.CORRUPT_DATA,
                    "completion reason", new IllegalArgumentException(
                            "sealed completion reason does not match finalizer reason"));
            return;
        }
        try {
            SealedRecording.write(
                    job.replayId, artifacts, reason, session.markers(), adapter.descriptor(),
                    indexWriter, manifestCodec);
        } catch (Throwable failure) {
            terminal(job, ReplayFailureCode.STORAGE_ERROR, "recording seal", failure);
            return;
        }
        load(job, artifacts.workspace(), Optional.of(reason));
    }

    /** Reads the seal; from here on every publication runs the same chain. */
    private void load(Job job, Path workspace, Optional<ReplayCompletionReason> expected) {
        try {
            SealedRecording.Seal seal = SealedRecording.read(workspace, indexReader, manifestCodec);
            if (expected.isPresent() && expected.get() != seal.reason()) {
                throw new IllegalStateException("seal reason differs");
            }
            job.seal = seal;
            job.deadline = clock.instant().plus(retryWindow);
        } catch (Throwable failure) {
            terminal(job, ReplayFailureCode.CORRUPT_DATA, "recording seal", failure);
            return;
        }
        attempt(job);
    }

    private void attempt(Job job) {
        if (suspended) {
            job.abandon();
            return;
        }
        final CompletionStage<Optional<ReplayRepository.ReplayRow>> rowStage;
        try {
            rowStage = Objects.requireNonNull(
                    replayRepository.find(job.replayId), "replay repository find result");
        } catch (Throwable failure) {
            fail(job, ReplayFailureCode.DATABASE_ERROR, "load replay row", failure);
            return;
        }
        rowStage.whenCompleteAsync((row, failure) -> {
            if (failure != null) {
                fail(job, ReplayFailureCode.DATABASE_ERROR, "load replay row", unwrap(failure));
                return;
            }
            if (row == null || row.isEmpty()) {
                fail(job, ReplayFailureCode.DATABASE_ERROR, "load replay row",
                        new ReplayNotFoundException(job.replayId));
                return;
            }
            prepare(job, row.orElseThrow());
        }, executor);
    }

    private void prepare(Job job, ReplayRepository.ReplayRow row) {
        AdapterDescriptor descriptor;
        try {
            descriptor = Objects.requireNonNull(adapter.descriptor(), "adapter.descriptor");
        } catch (Throwable failure) {
            terminal(job, ReplayFailureCode.INCOMPATIBLE_ADAPTER, "adapter descriptor", failure);
            return;
        }
        if (!descriptor.adapterId().equals(row.adapterId())
                || descriptor.protocolVersion() != row.protocolVersion()
                || descriptor.payloadVersion() != row.payloadVersion()) {
            terminal(job, ReplayFailureCode.INCOMPATIBLE_ADAPTER,
                    "adapter compatibility", new IllegalStateException("catalog adapter differs"));
            return;
        }
        RecordingSegmentAppender.RecordingArtifacts artifacts = job.seal.artifacts();
        if (row.status() == RecordingStatus.AVAILABLE) {
            job.markAvailable();
            cleanupWorkspace(artifacts.workspace());
            complete(job);
            return;
        }
        if (row.status() == RecordingStatus.FAILED || row.status() == RecordingStatus.DELETING) {
            job.markFailed(ReplayFailureCode.DATABASE_ERROR,
                    "recording is already terminal in the replay catalog");
            cleanupLease(job);
            complete(job);
            return;
        }
        CompletionStage<Void> lifecycle = row.status() == RecordingStatus.RECORDING
                ? transitionToFinalizing(job.replayId)
                : CompletableFuture.completedFuture(null);
        lifecycle.whenCompleteAsync((ignored, failure) -> {
            if (failure != null) {
                fail(job, ReplayFailureCode.DATABASE_ERROR,
                        "recording finalizing transition", unwrap(failure));
                return;
            }
            validateAndPublish(job, descriptor);
        }, executor);
    }

    private CompletionStage<Void> transitionToFinalizing(ReplayId replayId) {
        try {
            return Objects.requireNonNull(
                            replayRepository.transition(new ReplayRepository.ReplayTransition(
                                    replayId,
                                    RecordingStatus.RECORDING,
                                    RecordingStatus.FINALIZING,
                                    Optional.empty(),
                                    Optional.empty(),
                                    Optional.empty(),
                                    Optional.empty(),
                                    Optional.empty())),
                            "recording finalizing transition result")
                    .thenApply(ignored -> null);
        } catch (Throwable failure) {
            return CompletableFuture.failedFuture(failure);
        }
    }

    private void validateAndPublish(Job job, AdapterDescriptor descriptor) {
        CompletableFuture.supplyAsync(() -> validate(job), executor)
                .whenCompleteAsync((prepared, failure) -> {
                    if (failure != null) {
                        terminal(job, ReplayFailureCode.CORRUPT_DATA,
                                "replay artifact validation", unwrap(failure));
                        return;
                    }
                    publish(job, descriptor, prepared);
                }, executor);
    }

    private List<ReplayArtifactPublisher.TrackFiles> validate(Job job) {
        RecordingSegmentAppender.RecordingArtifacts artifacts = job.seal.artifacts();
        if (artifacts.tracks().isEmpty()
                || !(artifacts.tracks().getFirst().spec() instanceof dev.voldechse.replayframework.format.track.GlobalTrack)) {
            throw new ArtifactValidationException("a recording starts with its global track");
        }
        Path workspace = artifacts.workspace().toAbsolutePath().normalize();
        long segments = 0L;
        List<ReplayArtifactPublisher.TrackFiles> tracks = new ArrayList<>();
        for (int position = 0; position < artifacts.tracks().size(); position++) {
            TrackWriter.TrackArtifacts track = artifacts.tracks().get(position);
            if (track.spec().id().value() != position) {
                throw new ArtifactValidationException("track ids must follow their order");
            }
            ReplayIndex index = track.index();
            if (index.points().size() != artifacts.checkpointCount()) {
                throw new ArtifactValidationException("seek point count is inconsistent");
            }
            if (index.points().size() != artifacts.barriers().size()) {
                throw new ArtifactValidationException("barrier timeline count is inconsistent");
            }
            for (int ordinal = 0; ordinal < index.points().size(); ordinal++) {
                if (index.points().get(ordinal).elapsedNanos() != artifacts.barriers().elapsedNanos(ordinal)) {
                    throw new ArtifactValidationException("seek point time differs from the barrier timeline");
                }
            }
            Path trackDirectory = workspace.resolve(track.spec().directory()).normalize();
            if (!trackDirectory.startsWith(workspace)) {
                throw new ArtifactValidationException("track directory escapes workspace");
            }
            validateCheckpointFiles(track.checkpointFiles(), index, job.replayId, trackDirectory);
            validateArtifactList(track.segmentFiles(), "segments", "segment", job.replayId, trackDirectory);
            validateIndex(index, track.segmentFiles().size());
            segments += track.segmentFiles().size();

            Path indexFile = trackDirectory.resolve("index.bin").normalize();
            if (Files.isSymbolicLink(indexFile) || !Files.isRegularFile(indexFile, LinkOption.NOFOLLOW_LINKS)) {
                throw new ArtifactValidationException("index.bin is missing");
            }
            tracks.add(new ReplayArtifactPublisher.TrackFiles(
                    track.spec(), indexFile, track.segmentFiles(), track.checkpointFiles()));
        }
        if (segments != artifacts.segmentCount()) {
            throw new ArtifactValidationException("segment artifact count is inconsistent");
        }
        return tracks;
    }

    private void publish(
            Job job,
            AdapterDescriptor descriptor,
            List<ReplayArtifactPublisher.TrackFiles> tracks) {
        RecordingSegmentAppender.RecordingArtifacts artifacts = job.seal.artifacts();
        ReplayArtifactPublisher.PublishRequest request;
        try {
            request = new ReplayArtifactPublisher.PublishRequest(
                    job.replayId,
                    descriptor.adapterId(),
                    descriptor.protocolVersion(),
                    descriptor.registryFingerprint(),
                    descriptor.payloadVersion(),
                    artifacts.durationNanos(),
                    artifacts.barriers(),
                    tracks,
                    artifacts.diagnosticsFile()
                            .map(file -> new ReplayArtifactPublisher.FeatureFile(
                                    ReplayFeatures.DIAGNOSTICS, RecordingDiagnostics.PATH, file))
                            .stream()
                            .toList());
        } catch (Throwable failure) {
            terminal(job, ReplayFailureCode.CORRUPT_DATA, "publisher request", failure);
            return;
        }

        final CompletionStage<ReplayArtifactPublisher.PublishedReplay> publishStage;
        try {
            publishStage = Objects.requireNonNull(
                    artifactPublisher.publish(request), "artifact publisher result");
        } catch (Throwable failure) {
            fail(job, ReplayFailureCode.STORAGE_ERROR, "replay artifact publish", failure);
            return;
        }
        publishStage.whenCompleteAsync((published, failure) -> {
            if (failure != null) {
                fail(job, ReplayFailureCode.STORAGE_ERROR, "replay artifact publish", unwrap(failure));
                return;
            }
            try {
                validateManifest(published.manifest(), job, descriptor);
            } catch (Throwable validationFailure) {
                terminal(job, ReplayFailureCode.CORRUPT_DATA,
                        "published replay manifest", validationFailure);
                return;
            }
            writeMarkers(job).whenCompleteAsync((ignored, markerFailure) -> {
                if (markerFailure != null) {
                    fail(job, ReplayFailureCode.DATABASE_ERROR, "marker write", unwrap(markerFailure));
                    return;
                }
                persistAvailable(job, published.manifestSha256());
            }, executor);
        }, executor);
    }

    private CompletionStage<Void> writeMarkers(Job job) {
        try {
            return markerWriter.write(job.replayId, job.seal.markers());
        } catch (Throwable failure) {
            return CompletableFuture.failedFuture(failure);
        }
    }

    /** Stores the markers a session collected. */
    @FunctionalInterface
    interface MarkerWriter {
        /**
         * Stores the markers; writing the same markers again changes nothing.
         *
         * @param replayId the replay
         * @param markers the markers of the recording, possibly empty
         * @return completes when they are stored
         */
        CompletionStage<Void> write(ReplayId replayId, List<Marker> markers);
    }

    private void persistAvailable(Job job, String manifestSha256) {
        RecordingSegmentAppender.RecordingArtifacts artifacts = job.seal.artifacts();
        final CompletionStage<ReplayRepository.ReplayRow> transition;
        try {
            transition = Objects.requireNonNull(
                    replayRepository.transition(new ReplayRepository.ReplayTransition(
                            job.replayId,
                            RecordingStatus.FINALIZING,
                            RecordingStatus.AVAILABLE,
                            Optional.empty(),
                            Optional.of(clock.instant()),
                            Optional.of(job.seal.reason()),
                            Optional.empty(),
                            Optional.of(new ReplayRepository.ReplayMetrics(
                                    artifacts.durationNanos(),
                                    artifacts.payloadBytes(),
                                    artifacts.packetCount(),
                                    artifacts.segmentCount(),
                                    artifacts.checkpointCount(),
                                    manifestSha256)))),
                    "available transition result");
        } catch (Throwable failure) {
            fail(job, ReplayFailureCode.DATABASE_ERROR, "available transition", failure);
            return;
        }
        transition.whenCompleteAsync((ignored, failure) -> {
            if (failure != null) {
                fail(job, ReplayFailureCode.DATABASE_ERROR, "available transition", unwrap(failure));
                return;
            }
            job.markAvailable();
            cleanupWorkspace(artifacts.workspace());
            cleanupLease(job);
            complete(job);
        }, executor);
    }

    /**
     * A failed attempt. Storage and database failures are repeated until the
     * retry window ends; everything else cannot get better by waiting.
     */
    private void fail(Job job, ReplayFailureCode code, String stage, Throwable cause) {
        if (!retryable(cause) || job.deadline == null || !clock.instant().isBefore(job.deadline)) {
            terminal(job, code, stage, cause);
            return;
        }
        long delay = Math.min(RETRY_MAX.toMillis(), retryBase.toMillis() << Math.min(job.attempts, 10));
        job.attempts++;
        diagnostics.recordingIncident(RecordingIncidents.Kind.PUBLICATION_RETRY, job.replayId, cause);
        LOGGER.log(System.Logger.Level.WARNING,
                diagnostic(job, stage, cause) + "; attempt " + job.attempts + " failed, retrying in "
                        + delay + " ms", cause);
        try {
            CompletableFuture.delayedExecutor(delay, TimeUnit.MILLISECONDS, executor)
                    .execute(() -> attempt(job));
        } catch (Throwable rejected) {
            // The executor is gone: the server is stopping. The seal stays and
            // the next start continues the publication.
            job.abandon();
        }
    }

    private static boolean retryable(Throwable cause) {
        return !(cause instanceof ReplayNotFoundException
                || cause instanceof ReplayStateException
                || cause instanceof IllegalStateException
                || cause instanceof ArtifactValidationException);
    }

    private void terminal(Job job, ReplayFailureCode code, String stage, Throwable cause) {
        String description = diagnostic(job, stage, cause);
        LOGGER.log(System.Logger.Level.ERROR, description + ", code=" + code, cause);
        transitionToFailed(job.replayId, code, description)
                .whenCompleteAsync((ignored, transitionFailure) -> {
                    job.markFailed(code, description);
                    cleanupLease(job);
                    jobs.remove(job.replayId, job);
                    if (transitionFailure != null) {
                        job.result.completeExceptionally(unwrap(transitionFailure));
                    } else {
                        job.result.complete(job.session.map(RecordingSession.class::cast).orElse(null));
                    }
                }, executor);
    }

    private CompletionStage<ReplayRepository.ReplayRow> transitionToFailed(
            ReplayId replayId,
            ReplayFailureCode code,
            String description) {
        final CompletionStage<Optional<ReplayRepository.ReplayRow>> find;
        try {
            find = Objects.requireNonNull(replayRepository.find(replayId), "replay repository find result");
        } catch (Throwable failure) {
            return CompletableFuture.failedFuture(failure);
        }
        return find.thenCompose(row -> {
            if (row.isEmpty()) {
                return CompletableFuture.failedFuture(new ReplayNotFoundException(replayId));
            }
            ReplayRepository.ReplayRow current = row.orElseThrow();
            if (current.status() == RecordingStatus.AVAILABLE
                    || current.status() == RecordingStatus.FAILED
                    || current.status() == RecordingStatus.DELETING) {
                return CompletableFuture.completedFuture(current);
            }
            try {
                return replayRepository.transition(new ReplayRepository.ReplayTransition(
                        replayId,
                        current.status(),
                        RecordingStatus.FAILED,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(new ReplayRepository.FailureDetails(code, description, clock.instant())),
                        Optional.empty()));
            } catch (ReplayStateException conflict) {
                return replayRepository.find(replayId).thenCompose(latest -> latest
                        .map(CompletableFuture::completedFuture)
                        .orElseGet(() -> CompletableFuture.failedFuture(conflict)));
            } catch (Throwable failure) {
                return CompletableFuture.failedFuture(failure);
            }
        });
    }

    private void validateManifest(
            ReplayManifest manifest,
            Job job,
            AdapterDescriptor descriptor) {
        Objects.requireNonNull(manifest, "artifact publisher returned null manifest");
        if (!job.replayId.toString().equals(manifest.replayId())
                || !descriptor.adapterId().equals(manifest.adapterId())
                || descriptor.protocolVersion() != manifest.protocolVersion()
                || !descriptor.registryFingerprint().equals(manifest.registryFingerprint())
                || descriptor.payloadVersion() != manifest.payloadVersion()
                || job.seal.artifacts().durationNanos() != manifest.durationNanos()) {
            throw new ArtifactValidationException("published manifest metadata does not match recording");
        }
    }

    private static void validateArtifactList(
            List<Path> sources,
            String directory,
            String extension,
            ReplayId replayId,
            Path workspace) {
        for (int index = 0; index < sources.size(); index++) {
            validateArtifact(sources.get(index), workspace, directory, extension, index, replayId);
        }
    }

    private static Path validateArtifact(
            Path source,
            Path workspace,
            String directory,
            String extension,
            int index,
            ReplayId replayId) {
        if (source == null) {
            throw new ArtifactValidationException("artifact path is null");
        }
        Path normalized = source.toAbsolutePath().normalize();
        Path expectedName = Path.of(String.format("%08d.%s", index, extension));
        if (!expectedName.equals(normalized.getFileName())
                || normalized.getParent() == null
                || !directory.equals(normalized.getParent().getFileName().toString())) {
            throw new ArtifactValidationException("artifact ordinal or directory is invalid for " + replayId);
        }
        if (workspace != null && !normalized.startsWith(workspace)) {
            throw new ArtifactValidationException("artifact escapes recording workspace");
        }
        if (Files.isSymbolicLink(normalized)
                || !Files.isRegularFile(normalized, LinkOption.NOFOLLOW_LINKS)) {
            throw new ArtifactValidationException("artifact is missing or is not a regular file");
        }
        return normalized;
    }

    /**
     * Checks that a track's index starts at the beginning of the recording and
     * names the segments the track has. A track without segments anchors each
     * barrier at segment 0, offset 0, as playback expects.
     */
    static void validateIndex(ReplayIndex index, int segmentCount) {
        SeekPoint first = index.points().getFirst();
        if (first.elapsedNanos() != 0L || first.segmentOrdinal() != 0 || first.frameOffset() != 0L) {
            throw new ArtifactValidationException("seek index does not contain the initial checkpoint");
        }
        if (index.segments().size() != segmentCount) {
            throw new ArtifactValidationException("segment window count is inconsistent");
        }
    }

    /**
     * Checks that a track has exactly the checkpoint files its index declares
     * as stored, each in the checkpoint directory of its track under its
     * ordinal.
     */
    static void validateCheckpointFiles(
            java.util.Map<Integer, Path> checkpointFiles,
            ReplayIndex index,
            ReplayId replayId,
            Path trackDirectory) {
        for (SeekPoint point : index.points()) {
            Path file = checkpointFiles.get(point.checkpointOrdinal());
            if (point.checkpointStored() != (file != null)) {
                throw new ArtifactValidationException("checkpoint file does not match its seek point");
            }
            if (file != null) {
                validateArtifact(file, trackDirectory, "checkpoints", "checkpoint",
                        point.checkpointOrdinal(), replayId);
            }
        }
        if (checkpointFiles.size() > index.points().size()) {
            throw new ArtifactValidationException("checkpoint file without a seek point");
        }
    }

    private void cleanupWorkspace(Path workspace) {
        try {
            workspaceCleanup.accept(workspace);
        } catch (Throwable failure) {
            LOGGER.log(System.Logger.Level.WARNING,
                    "could not delete recording workspace " + workspace, failure);
        }
    }

    private void cleanupLease(Job job) {
        try {
            leaseManager.release(job.replayId).whenComplete((released, releaseFailure) -> {
                // The catalog state is already committed; the release is best effort.
            });
        } catch (Throwable ignored) {
            // Failure handling must not mask the original problem.
        }
    }

    private void complete(Job job) {
        jobs.remove(job.replayId, job);
        job.result.complete(job.session.map(RecordingSession.class::cast).orElse(null));
    }

    private static String diagnostic(Job job, String stage, Throwable cause) {
        return "recording " + stage + " failed; replay=" + job.replayId
                + job.session.map(session -> ", session=" + session.id()).orElse("")
                + ", cause=" + cause.getClass().getSimpleName();
    }

    private static Throwable unwrap(Throwable failure) {
        Throwable current = failure;
        while (current instanceof CompletionException && current.getCause() != null) {
            current = current.getCause();
        }
        return current;
    }

    /** One publication: the recording's identity, its seal and its retry state. */
    private static final class Job {
        final ReplayId replayId;
        final Optional<DefaultRecordingSession> session;
        final CompletableFuture<RecordingSession> result;
        volatile SealedRecording.Seal seal;
        volatile Instant deadline;
        volatile int attempts;

        Job(ReplayId replayId,
                Optional<DefaultRecordingSession> session,
                CompletableFuture<RecordingSession> result) {
            this.replayId = replayId;
            this.session = session;
            this.result = result;
        }

        void markAvailable() {
            session.ifPresent(DefaultRecordingSession::markAvailable);
        }

        void markFailed(ReplayFailureCode code, String description) {
            session.ifPresent(value -> value.markFinalizerFailed(code, description));
        }

        /** Leaves the catalog row and the workspace as they are. */
        void abandon() {
            result.completeExceptionally(
                    new FeatureUnavailableException("publication of " + replayId + " is suspended"));
        }
    }

    static final class ArtifactValidationException extends RuntimeException {
        private ArtifactValidationException(String message) {
            super(message);
        }
    }
}
