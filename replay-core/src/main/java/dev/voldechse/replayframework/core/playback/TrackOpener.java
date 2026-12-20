package dev.voldechse.replayframework.core.playback;

import dev.voldechse.replayframework.api.playback.PlaybackBufferOptions;
import dev.voldechse.replayframework.core.artifact.ReplayArtifactReader;
import dev.voldechse.replayframework.core.playback.buffer.PlaybackBuffer;
import dev.voldechse.replayframework.core.playback.cache.SegmentCache;
import dev.voldechse.replayframework.format.CorruptReplayArtifactException;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpoint;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpointReader;
import dev.voldechse.replayframework.format.index.ReplayIndex;
import dev.voldechse.replayframework.format.index.ReplayIndexReader;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.segment.ReplaySegmentReader;
import dev.voldechse.replayframework.format.index.SeekPoint;
import dev.voldechse.replayframework.format.index.SegmentWindow;
import dev.voldechse.replayframework.format.track.TrackSpec;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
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
            MergedTrackData.Track data) {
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
        Map<SeekPoint, CompletionStage<List<RawPacketFrame>>> cache = new ConcurrentHashMap<>();
        MergedTrackData.Track data = MergedTrackData.Track.of(
                PlaybackTimeline.adapt(buffer, point -> cachedCheckpoint(cache, prepared, point)),
                prepared.index());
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

    private CompletionStage<List<RawPacketFrame>> cachedCheckpoint(
            Map<SeekPoint, CompletionStage<List<RawPacketFrame>>> cache,
            PreparedTrack track,
            SeekPoint point) {
        CompletableFuture<List<RawPacketFrame>> loading = new CompletableFuture<>();
        CompletionStage<List<RawPacketFrame>> existing = cache.putIfAbsent(point, loading);
        if (existing != null) {
            return existing;
        }

        fetchAndDecodeCheckpoint(track, point)
                .whenComplete((frames, failure) -> {
                    if (failure != null) {
                        cache.remove(point, loading);
                        loading.completeExceptionally(failure);
                    } else {
                        loading.complete(frames);
                    }
                });
        return loading;
    }

    private CompletionStage<List<RawPacketFrame>> fetchAndDecodeCheckpoint(PreparedTrack track, SeekPoint point) {
        if (!point.checkpointStored()) {
            // The track had no content at this barrier: its state there is empty.
            return CompletableFuture.completedFuture(List.of());
        }
        ReplayManifest.ArtifactFile artifact = track.checkpoints().get(point.checkpointOrdinal());
        if (artifact == null) {
            return CompletableFuture.failedFuture(new CorruptReplayArtifactException(
                    "index references missing checkpoint ordinal: " + point.checkpointOrdinal()));
        }
        return CompletableFuture.supplyAsync(
                        () -> createTemporaryFile("replay-checkpoint-", ".bin"),
                        ioExecutor)
                .thenCompose(target -> artifactReader.fetchVerified(track.verified(), artifact, target)
                        .thenApplyAsync(fetched -> readCheckpoint(fetched, track.track(), point), ioExecutor)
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

    private List<RawPacketFrame> readCheckpoint(
            Path source,
            TrackSpec track,
            SeekPoint point) {
        try {
            ReplayCheckpoint checkpoint = checkpointReader.read(source, track);
            if (checkpoint.ordinal() != point.checkpointOrdinal()
                    || checkpoint.elapsedNanos() != point.elapsedNanos()) {
                throw new CompletionException(new CorruptReplayArtifactException(
                        "checkpoint does not match its seek point"));
            }
            return checkpoint.initializationFrames();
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
        for (SeekPoint point : index.points()) {
            if (point.elapsedNanos() > manifest.durationNanos()) {
                throw corrupt("index point exceeds replay duration");
            }
        }
        if (!manifest.barriers().isEmpty()) {
            if (manifest.barriers().size() != index.points().size()) {
                throw corrupt("index and manifest disagree on the number of barriers");
            }
            for (int ordinal = 0; ordinal < index.points().size(); ordinal++) {
                if (index.points().get(ordinal).elapsedNanos()
                        != manifest.barriers().elapsedNanos(ordinal)) {
                    throw corrupt("index barrier " + ordinal
                            + " differs from the shared barrier timeline");
                }
            }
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
        for (SeekPoint point : index.points()) {
            if (point.checkpointStored() != result.containsKey(point.checkpointOrdinal())) {
                throw corrupt("index and manifest disagree on checkpoint " + point.checkpointOrdinal());
            }
            if (point.checkpointStored()) {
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
