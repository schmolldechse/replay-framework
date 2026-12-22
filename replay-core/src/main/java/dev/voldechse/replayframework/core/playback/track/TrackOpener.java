package dev.voldechse.replayframework.core.playback.track;

import dev.voldechse.replayframework.core.artifact.ReplayArtifactReader;
import dev.voldechse.replayframework.core.playback.buffer.SegmentFrames;
import dev.voldechse.replayframework.core.playback.cache.CacheEntryLease;
import dev.voldechse.replayframework.core.playback.cache.SegmentCache;
import dev.voldechse.replayframework.core.playback.cache.SegmentCache.SegmentRef;
import dev.voldechse.replayframework.format.CorruptReplayArtifactException;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpoint;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpointReader;
import dev.voldechse.replayframework.format.index.ReplayIndex;
import dev.voldechse.replayframework.format.index.ReplayIndexReader;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.segment.ReplaySegmentReader;
import dev.voldechse.replayframework.format.segment.SegmentHeader;
import dev.voldechse.replayframework.format.track.TrackSpec;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Opens the tracks of replays for reading. Opening blocks. */
public final class TrackOpener {

    private final ReplayArtifactReader artifacts;
    private final SegmentCache segmentCache;
    private final ReplayIndexReader indexReader;
    private final ReplayCheckpointReader checkpointReader;
    private final ReplaySegmentReader segmentReader;

    public TrackOpener(
            ReplayArtifactReader artifacts,
            SegmentCache segmentCache,
            ReplayIndexReader indexReader,
            ReplayCheckpointReader checkpointReader,
            ReplaySegmentReader segmentReader) {
        this.artifacts = Objects.requireNonNull(artifacts, "artifacts");
        this.segmentCache = Objects.requireNonNull(segmentCache, "segmentCache");
        this.indexReader = Objects.requireNonNull(indexReader, "indexReader");
        this.checkpointReader = Objects.requireNonNull(checkpointReader, "checkpointReader");
        this.segmentReader = Objects.requireNonNull(segmentReader, "segmentReader");
    }

    /**
     * Reads a track's index and checks its segments and checkpoints against it.
     *
     * @throws CorruptReplayArtifactException when they do not fit together
     */
    public TrackReader open(ReplayArtifactReader.VerifiedReplay replay, TrackSpec track) throws IOException {
        ReplayManifest manifest = replay.manifest();
        ReplayManifest.ArtifactFile file = manifest.files(track).stream()
                .filter(candidate -> candidate.type() == ReplayManifest.ArtifactType.INDEX)
                .findFirst()
                .orElseThrow(() -> new CorruptReplayArtifactException("track has no index artifact"));
        ReplayIndex index = read(replay, file, indexReader::read);
        return new StoredTrack(
                replay, track, index,
                TrackArtifacts.segments(manifest, track, index),
                TrackArtifacts.checkpoints(manifest, track, index));
    }

    /** Reads an artifact through a temporary file. */
    private <T> T read(
            ReplayArtifactReader.VerifiedReplay replay,
            ReplayManifest.ArtifactFile artifact,
            Decoder<T> decoder) throws IOException {
        // In the reader's work directory, not the system temp: the reader moves the
        // verified download onto this file atomically, which fails across filesystems.
        Path target = artifacts.createWorkFile("replay-track-", ".bin");
        try {
            return decoder.decode(artifacts.fetchVerified(replay, artifact, target));
        } finally {
            try {
                Files.deleteIfExists(target);
            } catch (IOException ignored) {
                // A file left behind must not replace what was read.
            }
        }
    }

    @FunctionalInterface
    private interface Decoder<T> {
        T decode(Path file) throws IOException;
    }

    /** A track of a published replay. */
    private final class StoredTrack extends TrackReader {

        private final ReplayArtifactReader.VerifiedReplay replay;
        private final Map<Integer, ReplayManifest.ArtifactFile> checkpoints;

        private StoredTrack(
                ReplayArtifactReader.VerifiedReplay replay,
                TrackSpec track,
                ReplayIndex index,
                List<SegmentRef> segments,
                Map<Integer, ReplayManifest.ArtifactFile> checkpoints) {
            super(track, replay.manifest().barriers(), index, segments);
            this.replay = replay;
            this.checkpoints = checkpoints;
        }

        @Override
        protected ReplayCheckpoint stored(int ordinal) throws IOException {
            // The manifest and the index agree on which barriers have one; a track
            // without content at a barrier has none, and its state there is empty.
            ReplayManifest.ArtifactFile artifact = checkpoints.get(ordinal);
            if (artifact == null) {
                return ReplayCheckpoint.empty(ordinal);
            }
            ReplayCheckpoint checkpoint = TrackOpener.this.read(replay, artifact, checkpointReader::read);
            if (checkpoint.ordinal() != ordinal) {
                throw new CorruptReplayArtifactException("checkpoint does not belong to barrier " + ordinal);
            }
            return checkpoint;
        }

        @Override
        public LoadedSegment read(SegmentRef segment) throws IOException {
            long started = System.nanoTime();
            try (CacheEntryLease lease = segmentCache.ensureAvailable(replay, segment)) {
                long cached = System.nanoTime();
                ReplaySegmentReader.DecodedSegment decoded = segmentReader.read(lease.path());
                requireFits(decoded.header(), segment);
                return new LoadedSegment(
                        segment, SegmentFrames.of(decoded.frames(), decoded.frameOffsets()),
                        lease.fetched(), cached - started, System.nanoTime() - cached);
            } catch (CorruptReplayArtifactException | IllegalArgumentException damage) {
                throw new CorruptReplayArtifactException("segment " + segment.ordinal() + " of track "
                        + track().id().value() + ": " + damage.getMessage(), damage);
            }
        }

        private void requireFits(SegmentHeader header, SegmentRef segment) throws IOException {
            if (!replay.manifest().adapterId().equals(header.adapterId())) {
                throw new CorruptReplayArtifactException("adapter id does not match the manifest");
            }
            if (header.startElapsedNanos() != segment.startNanos()
                    || header.endElapsedNanos() != segment.endNanos()) {
                throw new CorruptReplayArtifactException("time bounds do not match the index: expected ["
                        + segment.startNanos() + ", " + segment.endNanos() + "] but decoded ["
                        + header.startElapsedNanos() + ", " + header.endElapsedNanos() + "]");
            }
        }
    }
}
