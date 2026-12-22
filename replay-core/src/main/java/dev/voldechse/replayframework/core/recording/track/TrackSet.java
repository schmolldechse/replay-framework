package dev.voldechse.replayframework.core.recording.track;

import dev.voldechse.replayframework.adapter.capture.TrackTarget;
import dev.voldechse.replayframework.adapter.checkpoint.BarrierCheckpointResult.Contribution;
import dev.voldechse.replayframework.api.recording.ReplayBudget;
import dev.voldechse.replayframework.core.recording.track.WriterFailures.CorruptWriterException;
import dev.voldechse.replayframework.core.recording.track.WriterFailures.StorageWriteException;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.checkpoint.StatePart;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import dev.voldechse.replayframework.format.track.TrackId;
import dev.voldechse.replayframework.format.track.TrackKey;
import dev.voldechse.replayframework.format.track.type.WorldDimension;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The tracks of one recording by key, in order of their IDs, and the
 * checkpoint barriers they share. Every track has one seek point per
 * barrier, including the barriers written before it was created; it has a
 * checkpoint file only where it had content.
 *
 * <p>Owned by the appender's writer thread.</p>
 */
public final class TrackSet {
    private final Path workspace;
    private final String adapterId;
    private final ReplayBudget budget;
    private final WorldDimensions dimensions;
    private final Map<TrackKey, TrackWriter> tracks = new LinkedHashMap<>();
    /** The checkpoint barriers written so far, by ordinal. */
    private final List<BarrierTimeline.Barrier> barriers = new ArrayList<>();

    public TrackSet(Path workspace, String adapterId, ReplayBudget budget, WorldDimensions dimensions) {
        this.workspace = Objects.requireNonNull(workspace, "workspace");
        this.adapterId = Objects.requireNonNull(adapterId, "adapterId");
        this.budget = Objects.requireNonNull(budget, "budget");
        this.dimensions = Objects.requireNonNull(dimensions, "dimensions");
    }

    /** The writer of a target's track; the track is created when the first thing for it arrives. */
    public TrackWriter track(TrackTarget target) throws IOException {
        TrackWriter existing = tracks.get(target.key());
        if (existing != null) {
            return existing;
        }
        TrackWriter created;
        try {
            created = TrackWriter.of(
                    target.describe(new TrackId(tracks.size()), this::dimension), workspace, adapterId, budget);
            for (BarrierTimeline.Barrier barrier : barriers) {
                created.writeBarrier(barrier, List.of(), List.of());
            }
        } catch (IllegalArgumentException formatFailure) {
            throw new CorruptWriterException(formatFailure);
        }
        tracks.put(target.key(), created);
        return created;
    }

    private WorldDimension dimension(String world) {
        return dimensions.of(world).orElseThrow(() -> new CorruptWriterException(
                new IllegalStateException("the server knows no dimension for the world " + world)));
    }

    /** Notes that a subject became part of the recording or left it. */
    public void presence(TrackTarget.Subject subject, boolean present, long elapsedNanos) throws IOException {
        ((SubjectTrackWriter) track(subject)).presence(present, elapsedNanos);
    }

    /**
     * Writes one checkpoint barrier. Each track gets the state contributed for
     * it and the frames its stream held in the barrier's window; every other
     * track gets a seek point without a checkpoint. A contribution without
     * content creates no track.
     *
     * @return every frame that was written to a checkpoint
     */
    public List<RawPacketFrame> writeBarrier(
            BarrierTimeline.Barrier barrier, List<Contribution> contributions, List<Folded> folded) throws IOException {
        Map<TrackKey, List<StatePart>> states = new HashMap<>();
        for (Contribution contribution : contributions) {
            if (!contribution.state().isEmpty()) {
                track(contribution.target());
                states.put(contribution.target().key(), contribution.state());
            }
        }
        Map<TrackKey, List<RawPacketFrame>> windows = new HashMap<>();
        for (Folded window : folded) {
            track(window.target());
            windows.put(window.target().key(), window.frames());
        }
        List<RawPacketFrame> written = new ArrayList<>();
        try {
            for (Map.Entry<TrackKey, TrackWriter> track : tracks.entrySet()) {
                written.addAll(track.getValue().writeBarrier(
                        barrier,
                        states.getOrDefault(track.getKey(), List.of()),
                        windows.getOrDefault(track.getKey(), List.of())));
            }
        } catch (IllegalArgumentException formatFailure) {
            throw new CorruptWriterException(formatFailure);
        }
        barriers.add(barrier);
        return written;
    }

    /**
     * The frames a track's stream held in a barrier's window.
     *
     * @param target the track
     * @param frames the frames in capture order, timed from the opening of the window
     */
    public record Folded(TrackTarget target, List<RawPacketFrame> frames) {
    }

    /** The checkpoint barriers written so far, shared by every track. */
    public BarrierTimeline barrierTimeline() {
        return BarrierTimeline.ofTimes(barriers.stream().map(BarrierTimeline.Barrier::elapsedNanos).toList());
    }

    /** The checkpoint barriers written so far. */
    public int barrierCount() {
        return barriers.size();
    }

    /** Finishes the open segment of every track. */
    public void finishAll() {
        tracks.values().forEach(TrackSet::finishSegment);
    }

    /** Aborts every track after a failure. */
    public void abortAll(Throwable cause) {
        tracks.values().forEach(track -> track.abort(cause));
    }

    /** The sealed artifacts of every track, in order of their IDs. */
    public List<TrackWriter.TrackArtifacts> artifacts() {
        return tracks.values().stream().map(TrackWriter::artifacts).toList();
    }

    /** Finishes the open segment of a track. */
    public static void finishSegment(TrackWriter track) {
        try {
            track.finishOpenSegment();
        } catch (IOException exception) {
            throw new StorageWriteException(exception);
        } catch (IllegalArgumentException formatFailure) {
            throw new CorruptWriterException(formatFailure);
        }
    }
}
