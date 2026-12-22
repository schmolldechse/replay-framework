package dev.voldechse.replayframework.core.recording.publication;

import dev.voldechse.replayframework.adapter.ReplayAdapter;
import dev.voldechse.replayframework.api.diagnostics.RecordingIncidents;
import dev.voldechse.replayframework.api.failure.FeatureUnavailableException;
import dev.voldechse.replayframework.api.failure.ReplayFailureCode;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.marker.Marker;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.api.recording.ReplayCompletionReason;
import dev.voldechse.replayframework.api.replay.ReplayNotFoundException;
import dev.voldechse.replayframework.api.replay.ReplayStateException;
import dev.voldechse.replayframework.core.artifact.ReplayArtifactPublisher;
import dev.voldechse.replayframework.core.artifact.ReplayStores;
import dev.voldechse.replayframework.core.diagnostics.ReplayDiagnostics;
import dev.voldechse.replayframework.core.port.ReplayRepository;
import dev.voldechse.replayframework.core.recording.session.DefaultRecordingSession;
import dev.voldechse.replayframework.core.recording.session.RecordingCoordinator;
import dev.voldechse.replayframework.core.recording.session.RecordingLeaseManager;
import dev.voldechse.replayframework.core.recording.track.TrackWriter;
import dev.voldechse.replayframework.core.recording.writer.RecordingSegmentAppender;
import dev.voldechse.replayframework.format.ReplayFeatures;
import dev.voldechse.replayframework.format.diagnostics.RecordingDiagnostics;
import dev.voldechse.replayframework.format.index.ReplayIndex;
import dev.voldechse.replayframework.format.index.ReplayIndexReader;
import dev.voldechse.replayframework.format.index.ReplayIndexWriter;
import dev.voldechse.replayframework.format.index.SeekPoint;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.manifest.ReplayManifestCodec;
import dev.voldechse.replayframework.format.track.type.GlobalTrack;
import dev.voldechse.replayframework.storage.identity.StoreId;
import java.io.IOException;
import java.io.InterruptedIOException;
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
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Publishes the recordings of this server: seals the workspace, uploads its
 * artifacts, writes the markers and makes the replay available.
 *
 * <p>From its seal on a recording is complete and on disk. A publication that
 * fails because the storage or the database is away is therefore repeated,
 * with growing pauses, for as long as the retry window allows. When the server
 * stops meanwhile, the seal stays and the next start {@link #resume resumes}
 * the publication.</p>
 *
 * <p>Publishing blocks and runs on a virtual thread, one per recording.</p>
 */
public final class ReplayFinalizer implements RecordingCoordinator.FinalizationHandler, RecordingResumption {
    private static final System.Logger LOGGER =
            System.getLogger(ReplayFinalizer.class.getName());
    private static final Duration RETRY_BASE = Duration.ofSeconds(5);
    private static final Duration RETRY_MAX = Duration.ofMinutes(5);

    private final ReplayRepository replayRepository;
    private final ReplayStores stores;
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
    /** The recordings that are being published here. */
    private final Set<ReplayId> publishing = ConcurrentHashMap.newKeySet();
    /** Recordings whose markers are being stored right now or wait for their next attempt. */
    private final Set<ReplayId> storingMarkers = ConcurrentHashMap.newKeySet();
    /** Opens when no further attempt may begin; every pause waits for it. */
    private final CountDownLatch suspension = new CountDownLatch(1);
    private volatile ReplayDiagnostics diagnostics = new ReplayDiagnostics();

    public ReplayFinalizer(
            ReplayRepository replayRepository,
            ReplayStores stores,
            ReplayArtifactPublisher artifactPublisher,
            ReplayIndexWriter indexWriter,
            ReplayAdapter adapter,
            RecordingLeaseManager leaseManager,
            MarkerWriter markerWriter,
            Executor executor,
            Clock clock,
            Consumer<Path> workspaceCleanup,
            Duration retryWindow) {
        this(replayRepository, stores, artifactPublisher, indexWriter, adapter, leaseManager, markerWriter,
                executor, clock, workspaceCleanup, retryWindow, RETRY_BASE);
    }

    ReplayFinalizer(
            ReplayRepository replayRepository,
            ReplayStores stores,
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
        this.stores = Objects.requireNonNull(stores, "stores");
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

    /** Reports incidents of publications to the runtime diagnostics. */
    public void reportTo(ReplayDiagnostics diagnostics) {
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
    }

    /** Lets no further attempt begin; the sealed recordings are continued at the next start. */
    @Override
    public void suspend() {
        suspension.countDown();
    }

    private boolean suspended() {
        return suspension.getCount() == 0L;
    }

    /** Waits before the next attempt; returns whether there may be one. */
    private boolean pause(Duration duration) throws InterruptedIOException {
        try {
            return !suspension.await(duration.toNanos(), TimeUnit.NANOSECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("interrupted between two attempts");
        }
    }

    /**
     * Stores the markers a running recording kept. One thread per recording
     * stores them at a time; what is added meanwhile is stored after.
     */
    @Override
    public void markersChanged(DefaultRecordingSession session) {
        if (!suspended() && storingMarkers.add(session.replayId())) {
            try {
                executor.execute(() -> storeMarkers(session));
            } catch (RuntimeException rejected) {
                storingMarkers.remove(session.replayId());
            }
        }
    }

    private void storeMarkers(DefaultRecordingSession session) {
        ReplayId replayId = session.replayId();
        int stored = 0;
        try {
            // A sealed recording carries its markers to publication.
            while (session.markers().size() > stored
                    && (stored == 0 || session.status() == RecordingStatus.RECORDING)) {
                List<Marker> markers = session.markers();
                try {
                    markerWriter.write(replayId, markers);
                    stored = markers.size();
                } catch (IOException | RuntimeException failure) {
                    LOGGER.log(System.Logger.Level.WARNING,
                            "could not store the markers of recording " + replayId + ", trying again", failure);
                    diagnostics.recordingIncident(RecordingIncidents.Kind.MARKER_WRITE_RETRY, replayId, failure);
                    if (!pause(retryBase) || session.status() != RecordingStatus.RECORDING) {
                        return;
                    }
                }
            }
        } catch (InterruptedIOException ended) {
            // The runtime is closing.
        } finally {
            storingMarkers.remove(replayId);
            if (stored > 0 && session.markers().size() > stored
                    && session.status() == RecordingStatus.RECORDING) {
                // One was added after the last look and before this thread let go.
                markersChanged(session);
            }
        }
    }

    /**
     * Publishes a recording that has ended. Returns when it is available or
     * failed; the session says which.
     *
     * @throws FeatureUnavailableException when the server stops before that
     */
    @Override
    public void finalize(DefaultRecordingSession session, ReplayCompletionReason reason) throws IOException {
        Objects.requireNonNull(reason, "reason");
        if (session.status() == RecordingStatus.AVAILABLE || session.status() == RecordingStatus.FAILED) {
            return;
        }
        Job job = new Job(session.replayId(), Optional.of(session));
        if (!publishing.add(job.replayId)) {
            throw new IllegalStateException("recording is already being published: " + job.replayId);
        }
        try {
            publish(job, seal(job, session, reason));
        } catch (StepFailure failure) {
            fail(job, failure);
        } finally {
            publishing.remove(job.replayId);
        }
    }

    /** Continues the publication of a sealed workspace in the background. */
    @Override
    public boolean resume(ReplayId replayId, Path workspace) {
        if (!SealedRecording.exists(workspace) || !publishing.add(replayId)) {
            return false;
        }
        boolean started = false;
        try {
            RecordingStatus status =
                    replayRepository.find(replayId).map(ReplayRepository.ReplayRow::status).orElse(null);
            if (status != RecordingStatus.RECORDING && status != RecordingStatus.FINALIZING) {
                return false;
            }
            leaseManager.acquire(replayId, (id, cause) ->
                    LOGGER.log(System.Logger.Level.WARNING, "lease of resumed publication " + id + " lost", cause));
            executor.execute(() -> continuePublication(new Job(replayId, Optional.empty()), workspace));
            started = true;
            return true;
        } finally {
            if (!started) {
                publishing.remove(replayId);
            }
        }
    }

    private void continuePublication(Job job, Path workspace) {
        try {
            publish(job, readSeal(workspace));
        } catch (StepFailure failure) {
            try {
                fail(job, failure);
            } catch (RuntimeException unrecorded) {
                LOGGER.log(System.Logger.Level.WARNING,
                        "could not record the failure of " + job.replayId, unrecorded);
            }
        } catch (IOException | RuntimeException ended) {
            LOGGER.log(System.Logger.Level.DEBUG, "publication of " + job.replayId + " ended", ended);
        } finally {
            publishing.remove(job.replayId);
        }
    }

    private SealedRecording.Seal seal(Job job, DefaultRecordingSession session, ReplayCompletionReason reason) {
        if (session.status() != RecordingStatus.FINALIZING) {
            throw StepFailure.last(ReplayFailureCode.INTERNAL_ERROR, "finalizer session state",
                    new IllegalStateException("finalizer requires FINALIZING, got " + session.status()));
        }
        RecordingSegmentAppender.RecordingArtifacts artifacts = session.sealedArtifacts()
                .orElseThrow(() -> StepFailure.last(ReplayFailureCode.CORRUPT_DATA, "sealed recording artifacts",
                        new IllegalStateException("artifacts are missing")));
        if (artifacts.completionReason().filter(sealed -> sealed != reason).isPresent()) {
            throw StepFailure.last(ReplayFailureCode.CORRUPT_DATA, "completion reason",
                    new IllegalArgumentException("sealed completion reason does not match finalizer reason"));
        }
        try {
            SealedRecording.write(
                    job.replayId, artifacts, reason, session.markers(), adapter.descriptor(),
                    indexWriter, manifestCodec);
        } catch (IOException | RuntimeException failure) {
            throw StepFailure.last(ReplayFailureCode.STORAGE_ERROR, "recording seal", failure);
        }
        SealedRecording.Seal seal = readSeal(artifacts.workspace());
        if (seal.reason() != reason) {
            throw StepFailure.last(ReplayFailureCode.CORRUPT_DATA, "recording seal",
                    new IllegalStateException("seal reason differs"));
        }
        return seal;
    }

    private SealedRecording.Seal readSeal(Path workspace) {
        try {
            return SealedRecording.read(workspace, indexReader, manifestCodec);
        } catch (IOException | RuntimeException failure) {
            throw StepFailure.last(ReplayFailureCode.CORRUPT_DATA, "recording seal", failure);
        }
    }

    /** Repeats the publication until it succeeds, cannot succeed or its time is up. */
    private void publish(Job job, SealedRecording.Seal seal) throws IOException {
        Instant deadline = clock.instant().plus(retryWindow);
        for (int attempt = 1; ; attempt++) {
            if (suspended()) {
                throw abandoned(job);
            }
            try {
                attempt(job, seal);
                return;
            } catch (StepFailure failure) {
                if (!failure.retryable || !clock.instant().isBefore(deadline)) {
                    throw failure;
                }
                Duration delay = delayAfter(attempt);
                diagnostics.recordingIncident(
                        RecordingIncidents.Kind.PUBLICATION_RETRY, job.replayId, failure.getCause());
                LOGGER.log(System.Logger.Level.WARNING,
                        diagnostic(job, failure) + "; attempt " + attempt + " failed, retrying in "
                                + delay.toMillis() + " ms", failure.getCause());
                if (!pause(delay)) {
                    throw abandoned(job);
                }
            }
        }
    }

    private Duration delayAfter(int attempt) {
        Duration delay = retryBase.multipliedBy(1L << Math.min(attempt - 1, 10));
        return delay.compareTo(RETRY_MAX) < 0 ? delay : RETRY_MAX;
    }

    /** Leaves the catalog row and the workspace as they are. */
    private static FeatureUnavailableException abandoned(Job job) {
        return new FeatureUnavailableException("publication of " + job.replayId + " is suspended");
    }

    private void attempt(Job job, SealedRecording.Seal seal) {
        ReplayRepository.ReplayRow row = step(ReplayFailureCode.DATABASE_ERROR, "load replay row",
                () -> replayRepository.find(job.replayId)
                        .orElseThrow(() -> new ReplayNotFoundException(job.replayId)));
        requireSameAdapter(row, seal.recordedWith());
        Path workspace = seal.artifacts().workspace();
        switch (row.status()) {
            case AVAILABLE -> {
                // An earlier attempt got through although its answer did not.
                job.markAvailable();
                cleanupWorkspace(workspace);
                releaseLease(job);
                return;
            }
            case FAILED, DELETING -> {
                job.markFailed(ReplayFailureCode.DATABASE_ERROR,
                        "recording is already terminal in the replay catalog");
                releaseLease(job);
                return;
            }
            case RECORDING -> step(ReplayFailureCode.DATABASE_ERROR, "recording finalizing transition",
                    () -> replayRepository.transition(transition(
                            job.replayId, RecordingStatus.RECORDING, RecordingStatus.FINALIZING)));
            default -> {
                // Already FINALIZING, from an attempt before.
            }
        }
        List<ReplayArtifactPublisher.TrackFiles> tracks;
        try {
            tracks = validate(job.replayId, seal.artifacts());
        } catch (RuntimeException failure) {
            throw StepFailure.last(ReplayFailureCode.CORRUPT_DATA, "replay artifact validation", failure);
        }
        ReplayArtifactPublisher.PublishRequest request = request(job.replayId, seal.artifacts(), seal.recordedWith(), tracks);
        StoreId store = place(job, row);
        ReplayArtifactPublisher.PublishedReplay published = step(
                ReplayFailureCode.STORAGE_ERROR, "replay artifact publish",
                () -> artifactPublisher.publish(stores.holding(job.replayId, store), request));
        try {
            validateManifest(published.manifest(), job.replayId, seal.artifacts(), seal.recordedWith());
        } catch (RuntimeException failure) {
            throw StepFailure.last(ReplayFailureCode.CORRUPT_DATA, "published replay manifest", failure);
        }
        step(ReplayFailureCode.DATABASE_ERROR, "marker write", () -> {
            markerWriter.write(job.replayId, seal.markers());
            return null;
        });
        step(ReplayFailureCode.DATABASE_ERROR, "available transition",
                () -> replayRepository.transition(available(job.replayId, seal, published.manifestSha256())));
        job.markAvailable();
        cleanupWorkspace(workspace);
        releaseLease(job);
    }

    /**
     * The store the recording goes to: the one an earlier attempt placed it in, even if new
     * recordings go elsewhere by now, else the active one. The catalog knows it before the first
     * file is written, so whatever an attempt leaves behind can be found and deleted.
     */
    private StoreId place(Job job, ReplayRepository.ReplayRow row) {
        if (row.store().isPresent()) {
            return row.store().get();
        }
        StoreId active = step(ReplayFailureCode.STORAGE_ERROR, "store for new recordings", stores::active);
        step(ReplayFailureCode.DATABASE_ERROR, "replay store in the catalog",
                () -> replayRepository.place(job.replayId, active));
        return active;
    }

    /**
     * The catalog and the seal name the adapter that recorded. The active one
     * does not matter: publishing reads no packet, and a recording may be
     * finished only after the server was updated.
     */
    private static void requireSameAdapter(ReplayRepository.ReplayRow row, SealedRecording.RecordedWith recordedWith) {
        if (!recordedWith.adapterId().equals(row.adapterId())
                || recordedWith.protocolVersion() != row.protocolVersion()
                || recordedWith.payloadVersion() != row.payloadVersion()) {
            throw StepFailure.last(ReplayFailureCode.CORRUPT_DATA, "recording adapter",
                    new IllegalStateException("the catalog names another adapter than the seal"));
        }
    }

    private static ReplayArtifactPublisher.PublishRequest request(
            ReplayId replayId,
            RecordingSegmentAppender.RecordingArtifacts artifacts,
            SealedRecording.RecordedWith recordedWith,
            List<ReplayArtifactPublisher.TrackFiles> tracks) {
        return new ReplayArtifactPublisher.PublishRequest(
                replayId,
                recordedWith.adapterId(),
                recordedWith.protocolVersion(),
                recordedWith.registryFingerprint(),
                recordedWith.payloadVersion(),
                artifacts.durationNanos(),
                artifacts.barriers(),
                tracks,
                artifacts.diagnosticsFile()
                        .map(file -> new ReplayArtifactPublisher.FeatureFile(
                                ReplayFeatures.DIAGNOSTICS, RecordingDiagnostics.PATH, file))
                        .stream()
                        .toList());
    }

    private ReplayRepository.ReplayTransition available(
            ReplayId replayId, SealedRecording.Seal seal, String manifestSha256) {
        RecordingSegmentAppender.RecordingArtifacts artifacts = seal.artifacts();
        return new ReplayRepository.ReplayTransition(
                replayId,
                RecordingStatus.FINALIZING,
                RecordingStatus.AVAILABLE,
                Optional.empty(),
                Optional.of(clock.instant()),
                Optional.of(seal.reason()),
                Optional.empty(),
                Optional.of(new ReplayRepository.ReplayMetrics(
                        artifacts.durationNanos(),
                        artifacts.payloadBytes(),
                        artifacts.packetCount(),
                        artifacts.segmentCount(),
                        artifacts.checkpointCount(),
                        manifestSha256)));
    }

    private static ReplayRepository.ReplayTransition transition(
            ReplayId replayId, RecordingStatus from, RecordingStatus to) {
        return new ReplayRepository.ReplayTransition(
                replayId, from, to,
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
    }

    /**
     * Ends a publication that cannot succeed.
     *
     * @throws RuntimeException when the catalog could not record the failure
     */
    private void fail(Job job, StepFailure failure) {
        String description = diagnostic(job, failure);
        LOGGER.log(System.Logger.Level.ERROR, description + ", code=" + failure.code, failure.getCause());
        try {
            recordFailure(job.replayId, failure.code, description);
        } finally {
            job.markFailed(failure.code, description);
            releaseLease(job);
        }
    }

    private void recordFailure(ReplayId replayId, ReplayFailureCode code, String description) {
        RecordingStatus current = replayRepository.find(replayId)
                .orElseThrow(() -> new ReplayNotFoundException(replayId))
                .status();
        if (current == RecordingStatus.AVAILABLE
                || current == RecordingStatus.FAILED
                || current == RecordingStatus.DELETING) {
            return;
        }
        try {
            replayRepository.transition(new ReplayRepository.ReplayTransition(
                    replayId,
                    current,
                    RecordingStatus.FAILED,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.of(new ReplayRepository.FailureDetails(code, description, clock.instant())),
                    Optional.empty()));
        } catch (ReplayStateException conflict) {
            // Another path finished the row meanwhile.
        }
    }

    private static List<ReplayArtifactPublisher.TrackFiles> validate(
            ReplayId replayId, RecordingSegmentAppender.RecordingArtifacts artifacts) {
        if (artifacts.tracks().isEmpty()
                || !(artifacts.tracks().getFirst().spec() instanceof GlobalTrack)) {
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
            Path trackDirectory = workspace.resolve(track.spec().directory()).normalize();
            if (!trackDirectory.startsWith(workspace)) {
                throw new ArtifactValidationException("track directory escapes workspace");
            }
            validateCheckpointFiles(track.checkpointFiles(), index, replayId, trackDirectory);
            validateArtifactList(track.segmentFiles(), "segments", "segment", replayId, trackDirectory);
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

    private static void validateManifest(
            ReplayManifest manifest,
            ReplayId replayId,
            RecordingSegmentAppender.RecordingArtifacts artifacts,
            SealedRecording.RecordedWith recordedWith) {
        if (!replayId.toString().equals(manifest.replayId())
                || !recordedWith.adapterId().equals(manifest.adapterId())
                || recordedWith.protocolVersion() != manifest.protocolVersion()
                || !recordedWith.registryFingerprint().equals(manifest.registryFingerprint())
                || recordedWith.payloadVersion() != manifest.payloadVersion()
                || artifacts.durationNanos() != manifest.durationNanos()) {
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
        if (first.segmentOrdinal() != 0 || first.frameOffset() != 0L) {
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
        for (int ordinal = 0; ordinal < index.points().size(); ordinal++) {
            Path file = checkpointFiles.get(ordinal);
            if (index.points().get(ordinal).checkpointStored() != (file != null)) {
                throw new ArtifactValidationException("checkpoint file does not match its seek point");
            }
            if (file != null) {
                validateArtifact(file, trackDirectory, "checkpoints", "checkpoint",
                        ordinal, replayId);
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

    private void releaseLease(Job job) {
        try {
            leaseManager.release(job.replayId);
        } catch (RuntimeException ignored) {
            // The catalog state is already committed; the lease runs out by itself.
        }
    }

    private static String diagnostic(Job job, StepFailure failure) {
        return "recording " + failure.stage + " failed; replay=" + job.replayId
                + job.session.map(session -> ", session=" + session.id()).orElse("")
                + ", cause=" + failure.getCause().getClass().getSimpleName();
    }

    private static <T> T step(ReplayFailureCode code, String stage, Step<T> work) {
        try {
            return work.run();
        } catch (IOException | RuntimeException failure) {
            throw new StepFailure(code, stage, failure, retryable(failure));
        }
    }

    private static boolean retryable(Throwable cause) {
        return !(cause instanceof ReplayNotFoundException
                || cause instanceof ReplayStateException
                || cause instanceof IllegalStateException);
    }

    /** Stores the markers of a recording in its metadata; repeating it stores none twice. */
    @FunctionalInterface
    interface MarkerWriter {
        void write(ReplayId replayId, List<Marker> markers) throws IOException;
    }

    @FunctionalInterface
    private interface Step<T> {
        T run() throws IOException;
    }

    /** A step of a publication that failed, with what the catalog and the log are told. */
    private static final class StepFailure extends RuntimeException {
        private final ReplayFailureCode code;
        private final String stage;
        private final boolean retryable;

        private StepFailure(ReplayFailureCode code, String stage, Throwable cause, boolean retryable) {
            super(stage, cause);
            this.code = code;
            this.stage = stage;
            this.retryable = retryable;
        }

        /** A failure that no further attempt changes. */
        private static StepFailure last(ReplayFailureCode code, String stage, Throwable cause) {
            return new StepFailure(code, stage, cause, false);
        }
    }

    /**
     * One publication.
     *
     * @param replayId the replay
     * @param session the session that recorded it; empty when a publication is resumed
     */
    private record Job(ReplayId replayId, Optional<DefaultRecordingSession> session) {

        private void markAvailable() {
            session.ifPresent(DefaultRecordingSession::markAvailable);
        }

        private void markFailed(ReplayFailureCode code, String description) {
            session.ifPresent(value -> value.markFinalizerFailed(code, description));
        }
    }

    static final class ArtifactValidationException extends RuntimeException {
        private ArtifactValidationException(String message) {
            super(message);
        }
    }
}
