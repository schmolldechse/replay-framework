package dev.voldechse.replayframework.core.recording;

import dev.voldechse.replayframework.adapter.AdapterDescriptor;
import dev.voldechse.replayframework.adapter.ReplayAdapter;
import dev.voldechse.replayframework.api.id.RecordingSessionId;
import dev.voldechse.replayframework.api.recording.RecordingSession;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.api.recording.ReplayCompletionReason;
import dev.voldechse.replayframework.api.recording.ReplayFailureCode;
import dev.voldechse.replayframework.core.artifact.ReplayArtifactPublisher;
import dev.voldechse.replayframework.core.port.ReplayRepository;
import dev.voldechse.replayframework.format.index.ReplayIndex;
import dev.voldechse.replayframework.format.index.ReplayIndexWriter;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.index.SeekPoint;
import dev.voldechse.replayframework.format.track.TrackKind;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import dev.voldechse.replayframework.format.ReplayFeatures;
import dev.voldechse.replayframework.format.diagnostics.RecordingDiagnostics;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * Publishes one sealed recording exactly once and owns its terminal catalog
 * transition.
 *
 * <p>The storage publisher is intentionally kept behind this boundary. The
 * finalizer therefore controls the ordering between the database lifecycle,
 * local index creation, manifest publication and the final {@code AVAILABLE}
 * transition.</p>
 */
final class ReplayFinalizer implements RecordingCoordinator.FinalizationHandler {
    private static final System.Logger LOGGER =
            System.getLogger(ReplayFinalizer.class.getName());


    private final ReplayRepository replayRepository;
    private final MarkerWriter markerWriter;
    private final ReplayArtifactPublisher artifactPublisher;
    private final ReplayIndexWriter indexWriter;
    private final ReplayAdapter adapter;
    private final RecordingLeaseManager leaseManager;
    private final Executor executor;
    private final Clock clock;
    private final Consumer<Path> workspaceCleanup;
    private final ConcurrentHashMap<RecordingSessionId, CompletableFuture<RecordingSession>>
            finalizations = new ConcurrentHashMap<>();

    ReplayFinalizer(
            ReplayRepository replayRepository,
            ReplayArtifactPublisher artifactPublisher,
            ReplayIndexWriter indexWriter,
            ReplayAdapter adapter,
            RecordingLeaseManager leaseManager,
            MarkerWriter markerWriter,
            Executor executor,
            Clock clock,
            Consumer<Path> workspaceCleanup) {
        this.markerWriter = Objects.requireNonNull(markerWriter, "markerWriter");
        this.replayRepository = Objects.requireNonNull(replayRepository, "replayRepository");
        this.artifactPublisher = Objects.requireNonNull(artifactPublisher, "artifactPublisher");
        this.indexWriter = Objects.requireNonNull(indexWriter, "indexWriter");
        this.adapter = Objects.requireNonNull(adapter, "adapter");
        this.leaseManager = Objects.requireNonNull(leaseManager, "leaseManager");
        this.executor = Objects.requireNonNull(executor, "executor");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.workspaceCleanup = Objects.requireNonNull(workspaceCleanup, "workspaceCleanup");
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
        CompletableFuture<RecordingSession> existing = finalizations.putIfAbsent(session.id(), created);
        if (existing != null) {
            return existing;
        }

        try {
            executor.execute(() -> begin(session, reason, created));
        } catch (Throwable failure) {
            finalizations.remove(session.id(), created);
            fail(session, created, ReplayFailureCode.INTERNAL_ERROR, "finalizer scheduling", failure);
        }
        return created;
    }

    private void begin(
            DefaultRecordingSession session,
            ReplayCompletionReason reason,
            CompletableFuture<RecordingSession> result) {
        if (session.status() == RecordingStatus.AVAILABLE
                || session.status() == RecordingStatus.FAILED) {
            complete(session, result);
            return;
        }
        if (session.status() != RecordingStatus.FINALIZING) {
            fail(session, result, ReplayFailureCode.INTERNAL_ERROR,
                    "finalizer session state", new IllegalStateException(
                            "finalizer requires FINALIZING, got " + session.status()));
            return;
        }

        Optional<RecordingSegmentAppender.RecordingArtifacts> sealed = session.sealedArtifacts();
        if (sealed.isEmpty()) {
            fail(session, result, ReplayFailureCode.CORRUPT_DATA,
                    "sealed recording artifacts", new IllegalStateException("artifacts are missing"));
            return;
        }
        RecordingSegmentAppender.RecordingArtifacts artifacts = sealed.orElseThrow();
        if (artifacts.completionReason().isPresent()
                && artifacts.completionReason().orElseThrow() != reason) {
            fail(session, result, ReplayFailureCode.CORRUPT_DATA,
                    "completion reason", new IllegalArgumentException(
                            "sealed completion reason does not match finalizer reason"));
            return;
        }

        final CompletionStage<Optional<ReplayRepository.ReplayRow>> rowStage;
        try {
            rowStage = Objects.requireNonNull(
                    replayRepository.find(session.replayId()),
                    "replay repository find result");
        } catch (Throwable failure) {
            fail(session, result, ReplayFailureCode.DATABASE_ERROR, "load replay row", failure);
            return;
        }
        rowStage.whenCompleteAsync((row, failure) -> {
            if (failure != null) {
                fail(session, result, ReplayFailureCode.DATABASE_ERROR, "load replay row", unwrap(failure));
                return;
            }
            if (row == null || row.isEmpty()) {
                fail(session, result, ReplayFailureCode.DATABASE_ERROR,
                        "load replay row", new ReplayRepository.ReplayNotFoundException(session.replayId()));
                return;
            }
            prepare(session, reason, artifacts, row.orElseThrow(), result);
        }, executor);
    }

    private void prepare(
            DefaultRecordingSession session,
            ReplayCompletionReason reason,
            RecordingSegmentAppender.RecordingArtifacts artifacts,
            ReplayRepository.ReplayRow row,
            CompletableFuture<RecordingSession> result) {
        AdapterDescriptor descriptor;
        try {
            descriptor = Objects.requireNonNull(adapter.descriptor(), "adapter.descriptor");
        } catch (Throwable failure) {
            fail(session, result, ReplayFailureCode.INCOMPATIBLE_ADAPTER,
                    "adapter descriptor", failure);
            return;
        }
        if (!descriptor.adapterId().equals(row.adapterId())
                || descriptor.protocolVersion() != row.protocolVersion()
                || descriptor.payloadVersion() != row.payloadVersion()) {
            fail(session, result, ReplayFailureCode.INCOMPATIBLE_ADAPTER,
                    "adapter compatibility", new IllegalStateException("catalog adapter differs"));
            return;
        }

        if (row.status() == RecordingStatus.AVAILABLE) {
            session.markAvailable();
            cleanupWorkspace(artifacts.workspace());
            complete(session, result);
            return;
        }
        if (row.status() == RecordingStatus.FAILED || row.status() == RecordingStatus.DELETING) {
            session.markFinalizerFailed(
                    ReplayFailureCode.DATABASE_ERROR,
                    "recording is already terminal in the replay catalog");
            complete(session, result);
            return;
        }

        CompletionStage<Void> lifecycle = ensureFinalizing(session.replayId(), row);
        lifecycle.whenCompleteAsync((ignored, failure) -> {
            if (failure != null) {
                fail(session, result, ReplayFailureCode.DATABASE_ERROR,
                        "recording finalizing transition", unwrap(failure));
                return;
            }
            prepareArtifacts(session, reason, artifacts, descriptor, result);
        }, executor);
    }

    private CompletionStage<Void> ensureFinalizing(
            dev.voldechse.replayframework.api.id.ReplayId replayId,
            ReplayRepository.ReplayRow row) {
        return switch (row.status()) {
            case RECORDING -> transitionToFinalizing(replayId);
            case FINALIZING -> CompletableFuture.completedFuture(null);
            case AVAILABLE, FAILED, DELETING -> CompletableFuture.completedFuture(null);
            case INITIALIZING -> CompletableFuture.failedFuture(
                    new IllegalStateException("replay is still initializing"));
        };
    }

    private CompletionStage<Void> transitionToFinalizing(
            dev.voldechse.replayframework.api.id.ReplayId replayId) {
        final CompletionStage<ReplayRepository.ReplayRow> transition;
        try {
            transition = Objects.requireNonNull(
                    replayRepository.transition(new ReplayRepository.ReplayTransition(
                            replayId,
                            RecordingStatus.RECORDING,
                            RecordingStatus.FINALIZING,
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty())),
                    "recording finalizing transition result");
        } catch (Throwable failure) {
            return CompletableFuture.failedFuture(failure);
        }
        return transition.thenApply(ignored -> null);
    }

    private void prepareArtifacts(
            DefaultRecordingSession session,
            ReplayCompletionReason reason,
            RecordingSegmentAppender.RecordingArtifacts artifacts,
            AdapterDescriptor descriptor,
            CompletableFuture<RecordingSession> result) {
        CompletableFuture.supplyAsync(
                        () -> prepareArtifactsSynchronously(session, artifacts),
                        executor)
                .whenCompleteAsync((prepared, failure) -> {
                    if (failure != null) {
                        ReplayFailureCode code = unwrap(failure) instanceof StorageBudgetException
                                ? ReplayFailureCode.STORAGE_ERROR
                                : ReplayFailureCode.CORRUPT_DATA;
                        fail(session, result, code,
                                "replay artifact validation", unwrap(failure));
                        return;
                    }
                    publish(session, reason, artifacts, descriptor, prepared, result);
                }, executor);
    }

    private PreparedArtifacts prepareArtifactsSynchronously(
            DefaultRecordingSession session,
            RecordingSegmentAppender.RecordingArtifacts artifacts) {
        if (artifacts.tracks().isEmpty()
                || artifacts.tracks().getFirst().descriptor().kind() != TrackKind.GLOBAL) {
            throw new ArtifactValidationException("a recording starts with its global track");
        }
        Path workspace = artifacts.workspace().toAbsolutePath().normalize();
        long segments = 0L;
        List<ReplayArtifactPublisher.TrackFiles> tracks = new java.util.ArrayList<>();
        long bytes = 0L;
        for (int position = 0; position < artifacts.tracks().size(); position++) {
            TrackWriter.TrackArtifacts track = artifacts.tracks().get(position);
            if (track.descriptor().id() != position) {
                throw new ArtifactValidationException("track ids must follow their order");
            }
            ReplayIndex index = track.index();
            if (index.points().size() != artifacts.checkpointCount()) {
                throw new ArtifactValidationException("seek point count is inconsistent");
            }
            Path trackDirectory = workspace.resolve(track.descriptor().directory()).normalize();
            if (!trackDirectory.startsWith(workspace)) {
                throw new ArtifactValidationException("track directory escapes workspace");
            }
            validateCheckpointFiles(track.checkpointFiles(), index, session.replayId(), trackDirectory);
            validateArtifactList(track.segmentFiles(), "segments", "segment",
                    session.replayId(), trackDirectory);
            validateIndex(index, track.segmentFiles().size());
            segments += track.segmentFiles().size();

            Path indexFile = trackDirectory.resolve("index.bin").normalize();
            if (Files.exists(indexFile, LinkOption.NOFOLLOW_LINKS)) {
                throw new ArtifactValidationException("index.bin already exists");
            }
            try {
                indexWriter.write(indexFile, index);
                bytes = Math.addExact(bytes, totalBytes(
                        track.segmentFiles(), track.checkpointFiles().values(), indexFile));
            } catch (IOException | ArithmeticException failure) {
                throw new ArtifactValidationException("could not create replay index", failure);
            }
            tracks.add(new ReplayArtifactPublisher.TrackFiles(
                    track.descriptor(), indexFile, track.segmentFiles(), track.checkpointFiles()));
        }
        if (segments != artifacts.segmentCount()) {
            throw new ArtifactValidationException("segment artifact count is inconsistent");
        }
        if (session.request().budget().maxPendingUploadBytes().isPresent()
                && bytes > session.request().budget().maxPendingUploadBytes().getAsLong()) {
            throw new StorageBudgetException("pending upload budget exceeded");
        }
        return new PreparedArtifacts(workspace, tracks);
    }

    private static long totalBytes(
            List<Path> segmentFiles, java.util.Collection<Path> checkpointFiles, Path indexFile)
            throws IOException {
        long bytes = 0L;
        for (Path source : segmentFiles) {
            bytes = Math.addExact(bytes, Files.size(source));
        }
        for (Path source : checkpointFiles) {
            bytes = Math.addExact(bytes, Files.size(source));
        }
        return Math.addExact(bytes, Files.size(indexFile));
    }

    private void publish(
            DefaultRecordingSession session,
            ReplayCompletionReason reason,
            RecordingSegmentAppender.RecordingArtifacts artifacts,
            AdapterDescriptor descriptor,
            PreparedArtifacts prepared,
            CompletableFuture<RecordingSession> result) {
        ReplayArtifactPublisher.PublishRequest request;
        try {
            request = new ReplayArtifactPublisher.PublishRequest(
                    session.replayId(),
                    descriptor.adapterId(),
                    descriptor.protocolVersion(),
                    descriptor.registryFingerprint(),
                    descriptor.payloadVersion(),
                    artifacts.durationNanos(),
                    prepared.tracks(),
                    artifacts.diagnosticsFile()
                            .map(file -> new ReplayArtifactPublisher.FeatureFile(
                                    ReplayFeatures.DIAGNOSTICS, RecordingDiagnostics.PATH, file))
                            .stream()
                            .toList());
        } catch (Throwable failure) {
            fail(session, result, ReplayFailureCode.CORRUPT_DATA,
                    "publisher request", failure);
            return;
        }

        final CompletionStage<ReplayArtifactPublisher.PublishedReplay> publishStage;
        try {
            publishStage = Objects.requireNonNull(
                    artifactPublisher.publish(request), "artifact publisher result");
        } catch (Throwable failure) {
            fail(session, result, ReplayFailureCode.STORAGE_ERROR,
                    "replay artifact publish", failure);
            return;
        }
        publishStage.whenCompleteAsync((published, failure) -> {
            if (failure != null) {
                fail(session, result, ReplayFailureCode.STORAGE_ERROR,
                        "replay artifact publish", unwrap(failure));
                return;
            }
            try {
                validateManifest(published.manifest(), session, artifacts, descriptor);
            } catch (Throwable validationFailure) {
                fail(session, result, ReplayFailureCode.CORRUPT_DATA,
                        "published replay manifest", validationFailure);
                return;
            }
            writeMarkers(session).whenCompleteAsync(
                    (ignored, markerFailure) -> persistAvailable(
                            session, reason, artifacts, published.manifestSha256(), result),
                    executor);
        }, executor);
    }

    /** Writes the markers of the session; a failure is logged and does not fail the recording. */
    private CompletionStage<Void> writeMarkers(DefaultRecordingSession session) {
        try {
            return markerWriter.write(session.replayId(), session.markers()).exceptionally(failure -> {
                LOGGER.log(System.Logger.Level.WARNING,
                        "could not write the markers of replay " + session.replayId(), unwrap(failure));
                return null;
            });
        } catch (RuntimeException failure) {
            LOGGER.log(System.Logger.Level.WARNING,
                    "could not write the markers of replay " + session.replayId(), failure);
            return CompletableFuture.completedFuture(null);
        }
    }

    /** Stores the markers a session collected. */
    @FunctionalInterface
    interface MarkerWriter {
        /**
         * @param replayId the replay
         * @param markers the markers of the recording, possibly empty
         * @return completes when they are stored
         */
        CompletionStage<Void> write(
                dev.voldechse.replayframework.api.id.ReplayId replayId,
                java.util.List<dev.voldechse.replayframework.api.marker.Marker> markers);
    }

    private void persistAvailable(
            DefaultRecordingSession session,
            ReplayCompletionReason reason,
            RecordingSegmentAppender.RecordingArtifacts artifacts,
            String manifestSha256,
            CompletableFuture<RecordingSession> result) {
        final CompletionStage<ReplayRepository.ReplayRow> transition;
        try {
            transition = Objects.requireNonNull(
                    replayRepository.transition(new ReplayRepository.ReplayTransition(
                            session.replayId(),
                            RecordingStatus.FINALIZING,
                            RecordingStatus.AVAILABLE,
                            Optional.empty(),
                            Optional.of(clock.instant()),
                            Optional.of(reason),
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
            fail(session, result, ReplayFailureCode.DATABASE_ERROR,
                    "available transition", failure);
            return;
        }
        transition.whenCompleteAsync((ignored, failure) -> {
            if (failure != null) {
                fail(session, result, ReplayFailureCode.DATABASE_ERROR,
                        "available transition", unwrap(failure));
                return;
            }
            session.markAvailable();
            cleanupWorkspace(artifacts.workspace());
            try {
                leaseManager.release(session.replayId()).whenComplete((released, releaseFailure) -> {
                    // AVAILABLE is already committed; a release diagnostic cannot revoke it.
                });
            } catch (Throwable ignoredReleaseFailure) {
                // AVAILABLE is already committed; release remains best effort.
            }
            complete(session, result);
        }, executor);
    }

    private void fail(
            DefaultRecordingSession session,
            CompletableFuture<RecordingSession> result,
            ReplayFailureCode code,
            String stage,
            Throwable cause) {
        String description = diagnostic(session, stage, cause);
        LOGGER.log(System.Logger.Level.ERROR, description + ", code=" + code, cause);
        transitionToFailed(session.replayId(), code, description)
                .whenCompleteAsync((ignored, transitionFailure) -> {
                    session.markFinalizerFailed(code, description);
                    try {
                        leaseManager.release(session.replayId()).whenComplete((released, releaseFailure) -> {
                            // The failure state is already local and persisted best effort.
                        });
                    } catch (Throwable ignoredReleaseFailure) {
                        // Failure handling must not mask the original finalizer problem.
                    }
                    finalizations.remove(session.id(), result);
                    if (transitionFailure != null) {
                        result.completeExceptionally(unwrap(transitionFailure));
                    } else {
                        result.complete(session);
                    }
                }, executor);
    }

    private CompletionStage<ReplayRepository.ReplayRow> transitionToFailed(
            dev.voldechse.replayframework.api.id.ReplayId replayId,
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
                return CompletableFuture.failedFuture(new ReplayRepository.ReplayNotFoundException(replayId));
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
            } catch (ReplayRepository.StatusTransitionConflictException conflict) {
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
            DefaultRecordingSession session,
            RecordingSegmentAppender.RecordingArtifacts artifacts,
            AdapterDescriptor descriptor) {
        Objects.requireNonNull(manifest, "artifact publisher returned null manifest");
        if (!session.replayId().toString().equals(manifest.replayId())
                || !descriptor.adapterId().equals(manifest.adapterId())
                || descriptor.protocolVersion() != manifest.protocolVersion()
                || !descriptor.registryFingerprint().equals(manifest.registryFingerprint())
                || descriptor.payloadVersion() != manifest.payloadVersion()
                || artifacts.durationNanos() != manifest.durationNanos()) {
            throw new ArtifactValidationException("published manifest metadata does not match recording");
        }
    }

    private static void validateArtifactList(
            List<Path> sources,
            String directory,
            String extension,
            dev.voldechse.replayframework.api.id.ReplayId replayId,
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
            dev.voldechse.replayframework.api.id.ReplayId replayId) {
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
            dev.voldechse.replayframework.api.id.ReplayId replayId,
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

    private void complete(
            DefaultRecordingSession session,
            CompletableFuture<RecordingSession> result) {
        finalizations.remove(session.id(), result);
        result.complete(session);
    }

    private static String diagnostic(
            DefaultRecordingSession session,
            String stage,
            Throwable cause) {
        return "recording " + stage + " failed; replay=" + session.replayId()
                + ", session=" + session.id()
                + ", cause=" + cause.getClass().getSimpleName();
    }

    private static Throwable unwrap(Throwable failure) {
        Throwable current = failure;
        while (current instanceof CompletionException && current.getCause() != null) {
            current = current.getCause();
        }
        return current;
    }

    private record PreparedArtifacts(Path workspace, List<ReplayArtifactPublisher.TrackFiles> tracks) {
    }

    static final class ArtifactValidationException extends RuntimeException {
        private ArtifactValidationException(String message) {
            super(message);
        }

        private ArtifactValidationException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    private static final class StorageBudgetException extends RuntimeException {
        private StorageBudgetException(String message) {
            super(message);
        }
    }
}
