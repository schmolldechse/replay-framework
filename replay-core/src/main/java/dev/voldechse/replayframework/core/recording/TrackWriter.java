package dev.voldechse.replayframework.core.recording;

import dev.voldechse.replayframework.api.recording.ReplayBudget;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpoint;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpointWriter;
import dev.voldechse.replayframework.format.segment.ReplaySegmentWriter;
import dev.voldechse.replayframework.format.index.ReplayIndex;
import dev.voldechse.replayframework.format.index.SeekPoint;
import dev.voldechse.replayframework.format.index.SegmentWindow;
import dev.voldechse.replayframework.format.segment.SegmentHeader;
import dev.voldechse.replayframework.format.track.SubjectStateTrack;
import dev.voldechse.replayframework.format.track.TrackSpec;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Writes the artifacts of one track of a recording: its segments, its
 * checkpoints and its index.
 *
 * <p>Every track has a seek point for every barrier of the recording, so the
 * checkpoint ordinals of all tracks are the same and every index starts at
 * ordinal 0. A track that starts later has seek points for the barriers
 * before it. A checkpoint file exists only for a barrier at which the track
 * had content. Owned by the writer thread of the recording.</p>
 */
class TrackWriter {

    private final TrackSpec spec;
    private final Path directory;
    private final String adapterId;
    private final ReplayBudget budget;
    private final List<Path> segmentFiles = new ArrayList<>();
    private final Map<Integer, Path> checkpointFiles = new TreeMap<>();
    private final List<SeekPoint> seekPoints = new ArrayList<>();
    private final List<SegmentWindow> segmentWindows = new ArrayList<>();

    private ReplaySegmentWriter segmentWriter;
    private Path segmentTarget;
    private int segmentOrdinal = -1;
    private int lastSealedSegmentOrdinal = -1;
    private long lastSealedSegmentLength;
    private long segmentStartElapsedNanos;

    TrackWriter(TrackSpec spec, Path workspace, String adapterId, ReplayBudget budget)
            throws IOException {
        this.spec = Objects.requireNonNull(spec, "spec");
        this.adapterId = Objects.requireNonNull(adapterId, "adapterId");
        this.budget = Objects.requireNonNull(budget, "budget");
        this.directory = safeDirectory(
                Objects.requireNonNull(workspace, "workspace"), spec.directory());
        Files.createDirectories(directory.resolve("segments"));
        Files.createDirectories(directory.resolve("checkpoints"));
    }

    /** Creates the writer of a track; a track type with something of its own to write has its own. */
    static TrackWriter of(TrackSpec spec, Path workspace, String adapterId, ReplayBudget budget) throws IOException {
        return spec instanceof SubjectStateTrack subject
                ? new SubjectTrackWriter(subject, workspace, adapterId, budget)
                : new TrackWriter(spec, workspace, adapterId, budget);
    }

    final TrackSpec spec() {
        return spec;
    }

    /** The description of the track as the manifest stores it, with what the recording learned meanwhile. */
    TrackSpec sealedSpec() {
        return spec;
    }

    /**
     * A checkpoint barrier of the recording.
     *
     * @param ordinal its position among the barriers
     * @param elapsedNanos its replay time
     * @param serverTick its server tick
     */
    record Barrier(int ordinal, long elapsedNanos, long serverTick) {
    }

    /**
     * Records the next barrier: the seek point that resumes after it and,
     * when the track has content there, its checkpoint file. Every frame is
     * stamped with the barrier's time and tick and numbered within the track.
     *
     * @param barrier the barrier; its ordinal must follow the previous one
     * @param state the frames that restore the track's state
     * @param window the frames the stream held in the barrier's window; they
     *               follow the state they were captured over
     * @return the frames of the checkpoint
     */
    List<RawPacketFrame> writeBarrier(Barrier barrier, List<RawPacketFrame> state, List<RawPacketFrame> window)
            throws IOException {
        if (barrier.ordinal() != seekPoints.size()) {
            throw new IllegalArgumentException("checkpoint ordinals of a track must be consecutive");
        }
        List<RawPacketFrame> frames = new ArrayList<>(state.size() + window.size());
        for (List<RawPacketFrame> part : List.of(state, window)) {
            for (RawPacketFrame frame : part) {
                frames.add(new RawPacketFrame(
                        barrier.elapsedNanos(), barrier.serverTick(), frames.size(),
                        frame.phase(), frame.packetId(), frame.payload(), frame.world()));
            }
        }
        if (!frames.isEmpty()) {
            Path target = artifact("checkpoints", barrier.ordinal(), "checkpoint");
            new ReplayCheckpointWriter(target, adapterId, spec)
                    .write(new ReplayCheckpoint(barrier.ordinal(), barrier.elapsedNanos(), frames));
            checkpointFiles.put(barrier.ordinal(), target);
        }
        long offset = segmentWriter == null ? lastSealedSegmentLength : segmentWriter.uncompressedLength();
        int seekSegment = segmentWriter == null ? Math.max(0, lastSealedSegmentOrdinal) : segmentOrdinal;
        seekPoints.add(new SeekPoint(
                barrier.elapsedNanos(), barrier.ordinal(), seekSegment, offset, !frames.isEmpty()));
        return frames;
    }

    /** Whether the open segment is older than the configured segment duration. */
    boolean segmentDurationReached(long elapsedNanos) {
        if (segmentWriter == null || segmentWriter.frameCount() == 0L) {
            return false;
        }
        Optional<Duration> limit = budget.maxSegmentDuration();
        if (limit.isEmpty()) {
            return false;
        }
        long limitNanos;
        try {
            limitNanos = limit.get().toNanos();
        } catch (ArithmeticException overflow) {
            limitNanos = Long.MAX_VALUE;
        }
        return Math.subtractExact(elapsedNanos, segmentStartElapsedNanos) >= limitNanos;
    }

    /** Whether the open segment reached the configured segment size. */
    boolean segmentSizeReached() {
        return segmentWriter != null && segmentWriter.uncompressedLength() >= budget.maxSegmentBytes();
    }

    /**
     * Appends a frame, opening a segment when none is open.
     *
     * @return whether a new segment was opened for the frame
     */
    boolean append(RawPacketFrame frame) throws IOException {
        Objects.requireNonNull(frame, "frame");
        boolean opened = false;
        if (segmentWriter == null) {
            int nextOrdinal = segmentOrdinal + 1;
            Path target = artifact("segments", nextOrdinal, "segment");
            segmentWriter = new ReplaySegmentWriter(target, adapterId, spec);
            segmentTarget = target;
            segmentOrdinal = nextOrdinal;
            segmentStartElapsedNanos = frame.elapsedNanos();
            opened = true;
        }
        segmentWriter.append(frame);
        return opened;
    }

    /** Seals the open segment, if any. */
    void finishOpenSegment() throws IOException {
        if (segmentWriter == null) {
            return;
        }
        long sealedLength = segmentWriter.uncompressedLength();
        SegmentHeader header = segmentWriter.finish();
        segmentFiles.add(segmentTarget);
        segmentWindows.add(new SegmentWindow(
                header.startElapsedNanos(), header.endElapsedNanos(), header.frameCount()));
        lastSealedSegmentOrdinal = segmentOrdinal;
        lastSealedSegmentLength = sealedLength;
        segmentWriter = null;
        segmentTarget = null;
    }

    /** Discards the open segment after a failure. */
    void abort(Throwable cause) {
        if (segmentWriter == null) {
            return;
        }
        try {
            segmentWriter.abort();
        } catch (IOException cleanupFailure) {
            cause.addSuppressed(cleanupFailure);
        }
        segmentWriter = null;
        segmentTarget = null;
    }

    /** The sealed artifacts of this track. */
    TrackArtifacts artifacts() {
        return new TrackArtifacts(
                sealedSpec(),
                segmentFiles,
                checkpointFiles,
                ReplayIndex.of(seekPoints, segmentWindows));
    }

    private Path artifact(String kind, int ordinal, String suffix) {
        Path target = directory.resolve(kind).resolve("%08d.%s".formatted(ordinal, suffix)).normalize();
        if (!target.startsWith(directory)) {
            throw new SecurityException("artifact path escapes the track directory");
        }
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalStateException("artifact target already exists: " + target.getFileName());
        }
        return target;
    }

    private static Path safeDirectory(Path workspace, String relative) {
        Path resolved = workspace.resolve(relative).normalize();
        if (!resolved.startsWith(workspace)) {
            throw new SecurityException("track directory escapes the recording workspace");
        }
        if (Files.isSymbolicLink(resolved)) {
            throw new SecurityException("track directory must not be a symbolic link");
        }
        return resolved;
    }

    /**
     * The sealed artifacts of one track.
     *
     * @param spec the track specification, including recorded presence
     * @param segmentFiles segments in order
     * @param checkpointFiles the checkpoint files by barrier ordinal; a barrier
     *     at which the track had no content has none
     * @param index the track's index
     */
    record TrackArtifacts(
            TrackSpec spec,
            List<Path> segmentFiles,
            Map<Integer, Path> checkpointFiles,
            ReplayIndex index) {
        TrackArtifacts {
            Objects.requireNonNull(spec, "spec");
            segmentFiles = List.copyOf(segmentFiles);
            checkpointFiles = Map.copyOf(checkpointFiles);
            Objects.requireNonNull(index, "index");
        }
    }
}
