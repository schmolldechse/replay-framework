package dev.voldechse.replayframework.core.playback;

import dev.voldechse.replayframework.api.playback.PlaybackBufferOptions;
import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.core.artifact.ReplayArtifactReader;
import dev.voldechse.replayframework.core.playback.buffer.PlaybackBuffer;
import dev.voldechse.replayframework.core.playback.buffer.PrefetchPlanner;
import dev.voldechse.replayframework.core.playback.cache.SegmentCache;
import dev.voldechse.replayframework.format.CorruptReplayArtifactException;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpoint;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpointReader;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import dev.voldechse.replayframework.format.index.ReplayIndex;
import dev.voldechse.replayframework.format.index.ReplayIndexReader;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.segment.ReplaySegmentReader;
import dev.voldechse.replayframework.format.index.SegmentWindow;
import dev.voldechse.replayframework.format.track.TrackSpec;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Opens the playback data of one track: reads and checks its index, maps its
 * segments and checkpoints, and builds the buffer and the checkpoint cache
 * that playback reads it through.
 *
 * <p>Opening has two phases. {@link #prepare} fetches and checks the
 * artifacts and holds no resources; {@link #open(PreparedTrack,
 * PlaybackBufferOptions)} then builds the buffer. The scene prepares all its
 * tracks before it opens any, so a failed track leaves no buffer behind.</p>
 */
final class TrackOpener {

    private static final Pattern SEGMENT_PATH =
            Pattern.compile("segments/([0-9]+)\\.segment");
    private static final Pattern CHECKPOINT_PATH =
            Pattern.compile("checkpoints/([0-9]+)\\.checkpoint");

    private final ReplayArtifactReader artifactReader;
    private final SegmentCache segmentCache;
    private final ReplayIndexReader indexReader;
    private final ReplayCheckpointReader checkpointReader;
    private final ReplaySegmentReader segmentReader;
    private final Executor ioExecutor;

    TrackOpener(
            ReplayArtifactReader artifactReader,
            SegmentCache segmentCache,
            ReplayIndexReader indexReader,
            ReplayCheckpointReader checkpointReader,
            ReplaySegmentReader segmentReader,
            Executor ioExecutor) {
        this.artifactReader = Objects.requireNonNull(artifactReader, "artifactReader");
        this.segmentCache = Objects.requireNonNull(segmentCache, "segmentCache");
        this.indexReader = Objects.requireNonNull(indexReader, "indexReader");
        this.checkpointReader = Objects.requireNonNull(checkpointReader, "checkpointReader");
        this.segmentReader = Objects.requireNonNull(segmentReader, "segmentReader");
        this.ioExecutor = Objects.requireNonNull(ioExecutor, "ioExecutor");
    }

    /** Prepares and opens a track in one go, as for a state track read on demand. */
    CompletionStage<OpenedTrack> open(
            ReplayArtifactReader.VerifiedReplay verified,
            TrackSpec track,
            PlaybackBufferOptions options) {
        return open(verified, track, options, PlaybackBuffer.Shared.standalone(options));
    }

    /** Prepares and opens a track in one go, as a buffer of a session. */
    CompletionStage<OpenedTrack> open(
            ReplayArtifactReader.VerifiedReplay verified,
            TrackSpec track,
            PlaybackBufferOptions options,
            PlaybackBuffer.Shared shared) {
        return prepare(verified, track).thenApply(prepared -> open(prepared, options, shared));
    }

    /** Fetches and checks a track's index, segments and checkpoints without opening anything. */
    CompletionStage<PreparedTrack> prepare(ReplayArtifactReader.VerifiedReplay verified, TrackSpec track) {
        ReplayManifest manifest = verified.manifest();
        return fetchAndReadIndex(verified, track).thenApply(index -> new PreparedTrack(
                verified,
                track,
                index,
                buildSegmentRefs(manifest, track, index),
                buildCheckpointFiles(manifest, track, index)));
    }

    /**
     * The checked artifacts of one track.
     *
     * @param verified the replay the track belongs to
     * @param track the track
     * @param index its seek index
     * @param segments its segments with their time windows
     * @param checkpoints its checkpoint artifacts by ordinal
     */
    record PreparedTrack(
            ReplayArtifactReader.VerifiedReplay verified,
            TrackSpec track,
            ReplayIndex index,
            List<SegmentCache.SegmentRef> segments,
            Map<Integer, ReplayManifest.ArtifactFile> checkpoints) {
    }

    /**
     * An opened track.
     *
     * @param descriptor the track
     * @param index its seek index
     * @param buffer the buffer its frames are read through; the owner closes it
     * @param data the track's frames and checkpoints for playback
     */
    record OpenedTrack(
            TrackSpec descriptor,
            ReplayIndex index,
            PlaybackBuffer buffer,
            MergedTrackData.TrackData data) {
    }

    /** Builds the buffer and checkpoint cache of a prepared track. */
    OpenedTrack open(PreparedTrack prepared, PlaybackBufferOptions options) {
        return open(prepared, options, PlaybackBuffer.Shared.standalone(options));
    }

    /** Builds the buffer and checkpoint cache of a prepared track, as a buffer of a session. */
    OpenedTrack open(PreparedTrack prepared, PlaybackBufferOptions options, PlaybackBuffer.Shared shared) {
        Objects.requireNonNull(options, "options");
        PlaybackBuffer buffer = new PlaybackBuffer(
                prepared.verified(),
                prepared.segments(),
                prepared.track(),
                artifactReader,
                segmentCache,
                segmentReader,
                options,
                ioExecutor,
                shared);
        MergedTrackData.TrackData data = new BufferedTrack(prepared, buffer);
        return new OpenedTrack(prepared.track(), prepared.index(), buffer, data);
    }

    private CompletionStage<ReplayIndex> fetchAndReadIndex(
            ReplayArtifactReader.VerifiedReplay verified,
            TrackSpec track) {
        ReplayManifest.ArtifactFile indexArtifact = verified.manifest().files(track).stream()
                .filter(file -> file.type() == ReplayManifest.ArtifactType.INDEX)
                .findFirst()
                .orElseThrow(() -> new CompletionException(
                        new CorruptReplayArtifactException("track has no index artifact")));

        return CompletableFuture.supplyAsync(
                        () -> createTemporaryFile("replay-index-", ".bin"),
                        ioExecutor)
                .thenCompose(target -> artifactReader.fetchVerified(
                                verified,
                                indexArtifact,
                                target)
                        .thenApplyAsync(this::readIndex, ioExecutor)
                        .whenComplete((ignored, failure) -> deleteQuietly(target)));
    }

    /** The frames of an opened track, read through its buffer, and its checkpoints, each read once. */
    private final class BufferedTrack implements MergedTrackData.TrackData {
        private final PreparedTrack track;
        private final PlaybackBuffer buffer;
        private final Map<Integer, CompletionStage<ReplayCheckpoint>> checkpoints = new ConcurrentHashMap<>();

        private BufferedTrack(PreparedTrack track, PlaybackBuffer buffer) {
            this.track = track;
            this.buffer = buffer;
        }

        @Override
        public CompletionStage<PlaybackTimeline.BufferProgress> ensureAvailable(
                Duration position, PlaybackSpeed speed, PrefetchPlanner.Direction direction) {
            return buffer.ensureAvailable(position, speed, direction).thenApply(BufferedTrack::progress);
        }

        @Override
        public CompletionStage<ReplayCheckpoint> checkpoint(BarrierTimeline.Barrier barrier) {
            int ordinal = barrier.ordinal();
            CompletableFuture<ReplayCheckpoint> loading = new CompletableFuture<>();
            CompletionStage<ReplayCheckpoint> existing = checkpoints.putIfAbsent(ordinal, loading);
            if (existing != null) {
                return existing;
            }
            complete(ordinal).whenComplete((checkpoint, failure) -> {
                if (failure != null) {
                    checkpoints.remove(ordinal, loading);
                    loading.completeExceptionally(failure);
                } else {
                    loading.complete(checkpoint);
                }
            });
            return loading;
        }

        /** Reads a checkpoint and, when it has one, its base. */
        private CompletionStage<ReplayCheckpoint> complete(int ordinal) {
            return fetchAndDecodeCheckpoint(track, ordinal).thenCompose(stored -> {
                if (stored.base().isEmpty()) {
                    return CompletableFuture.completedFuture(stored);
                }
                return checkpoint(track.verified().manifest().barriers().barriers().get(stored.base().getAsInt()))
                        .thenApply(base -> {
                            try {
                                return stored.on(base);
                            } catch (IllegalArgumentException mismatch) {
                                throw new CompletionException(
                                        new CorruptReplayArtifactException(mismatch.getMessage(), mismatch));
                            }
                        });
            });
        }

        @Override
        public CompletionStage<List<RawPacketFrame>> framesBetween(Duration startInclusive, Duration endExclusive) {
            return buffer.framesBetween(startInclusive, endExclusive);
        }

        @Override
        public CompletionStage<List<RawPacketFrame>> framesAfter(
                BarrierTimeline.Barrier barrier, Duration endExclusive) {
            return buffer.framesAfter(
                    track.index().points().get(barrier.ordinal()), barrier.elapsedNanos(), endExclusive);
        }

        @Override
        public PlaybackTimeline.BufferProgress progress(Duration position) {
            return progress(buffer.progress(position));
        }

        private static PlaybackTimeline.BufferProgress progress(PlaybackBuffer.BufferProgress progress) {
            return new PlaybackTimeline.BufferProgress(
                    progress.bufferedBehind(), progress.bufferedAhead(), progress.minimumResumeSatisfied());
        }

        @Override
        public void close() {
            buffer.close();
        }
    }

    private CompletionStage<ReplayCheckpoint> fetchAndDecodeCheckpoint(PreparedTrack track, int ordinal) {
        // The manifest and the index agree on which barriers have one; a track
        // without content at a barrier has none, and its state there is empty.
        ReplayManifest.ArtifactFile artifact = track.checkpoints().get(ordinal);
        if (artifact == null) {
            return CompletableFuture.completedFuture(ReplayCheckpoint.empty(ordinal));
        }
        return CompletableFuture.supplyAsync(
                        () -> createTemporaryFile("replay-checkpoint-", ".bin"),
                        ioExecutor)
                .thenCompose(target -> artifactReader.fetchVerified(track.verified(), artifact, target)
                        .thenApplyAsync(fetched -> readCheckpoint(fetched, ordinal), ioExecutor)
                        .whenComplete((ignored, failure) -> deleteQuietly(target)));
    }

    private ReplayIndex readIndex(Path source) {
        try {
            ReplayIndex index = indexReader.read(source);
            return index;
        } catch (IOException exception) {
            throw new CompletionException(exception);
        }
    }

    private ReplayCheckpoint readCheckpoint(Path source, int ordinal) {
        try {
            ReplayCheckpoint checkpoint = checkpointReader.read(source);
            if (checkpoint.ordinal() != ordinal) {
                throw corrupt("checkpoint does not belong to barrier " + ordinal);
            }
            return checkpoint;
        } catch (IOException exception) {
            throw new CompletionException(exception);
        }
    }

    /**
     * The segments of one track with their time windows, which its index
     * declares. A track may have no segments; then its index holds only
     * barrier positions.
     */
    static List<SegmentCache.SegmentRef> buildSegmentRefs(
            ReplayManifest manifest,
            TrackSpec track,
            ReplayIndex index) {
        if (manifest.barriers().size() != index.points().size()) {
            throw corrupt("index and manifest disagree on the number of barriers");
        }
        Map<Integer, ReplayManifest.ArtifactFile> filesByOrdinal = new HashMap<>();
        for (ReplayManifest.ArtifactFile artifact : manifest.files(track)) {
            if (artifact.type() != ReplayManifest.ArtifactType.SEGMENT) {
                continue;
            }
            int ordinal = parseOrdinal(artifact.trackPath(), SEGMENT_PATH, "segment");
            if (filesByOrdinal.putIfAbsent(ordinal, artifact) != null) {
                throw corrupt("duplicate segment ordinal: " + ordinal);
            }
        }
        List<SegmentWindow> windows = index.segments();
        if (filesByOrdinal.size() != windows.size()) {
            throw corrupt("index and manifest disagree on the segments of the track");
        }
        List<SegmentCache.SegmentRef> result = new ArrayList<>(windows.size());
        for (int ordinal = 0; ordinal < windows.size(); ordinal++) {
            ReplayManifest.ArtifactFile file = filesByOrdinal.get(ordinal);
            if (file == null) {
                throw corrupt("index references a missing segment artifact: " + ordinal);
            }
            SegmentWindow window = windows.get(ordinal);
            if (window.endNanos() > manifest.durationNanos()) {
                throw corrupt("segment exceeds replay duration: " + ordinal);
            }
            result.add(new SegmentCache.SegmentRef(ordinal, file, window.startNanos(), window.endNanos()));
        }
        return List.copyOf(result);
    }

    /** The checkpoint artifacts by barrier ordinal; they are exactly the barriers the index declares as stored. */
    private static Map<Integer, ReplayManifest.ArtifactFile> buildCheckpointFiles(
            ReplayManifest manifest,
            TrackSpec track,
            ReplayIndex index) {
        Map<Integer, ReplayManifest.ArtifactFile> result = new HashMap<>();
        for (ReplayManifest.ArtifactFile artifact : manifest.files(track)) {
            if (artifact.type() != ReplayManifest.ArtifactType.CHECKPOINT) {
                continue;
            }
            int ordinal = parseOrdinal(artifact.trackPath(), CHECKPOINT_PATH, "checkpoint");
            if (result.putIfAbsent(ordinal, artifact) != null) {
                throw corrupt("duplicate checkpoint ordinal: " + ordinal);
            }
        }
        int stored = 0;
        for (int ordinal = 0; ordinal < index.points().size(); ordinal++) {
            boolean declared = index.points().get(ordinal).checkpointStored();
            if (declared != result.containsKey(ordinal)) {
                throw corrupt("index and manifest disagree on checkpoint " + ordinal);
            }
            if (declared) {
                stored++;
            }
        }
        if (stored != result.size()) {
            throw corrupt("manifest has a checkpoint artifact the index does not declare");
        }
        return Map.copyOf(result);
    }

    private static int parseOrdinal(String path, Pattern pattern, String type) {
        Matcher matcher = pattern.matcher(path);
        if (!matcher.matches()) {
            throw corrupt("invalid " + type + " artifact path: " + path);
        }
        try {
            return Integer.parseInt(matcher.group(1));
        } catch (NumberFormatException exception) {
            throw corrupt(type + " ordinal is outside the supported range: " + path);
        }
    }

    private static CompletionException corrupt(String message) {
        return new CompletionException(new CorruptReplayArtifactException(message));
    }

    // In the reader's work directory, not the system temp: the reader moves the
    // verified download onto this file atomically, which fails across filesystems.
    private Path createTemporaryFile(String prefix, String suffix) {
        try {
            return artifactReader.createWorkFile(prefix, suffix);
        } catch (IOException exception) {
            throw new CompletionException(exception);
        }
    }

    private static void deleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
            // A temporary-file cleanup failure must not replace the playback result.
        }
    }
}
