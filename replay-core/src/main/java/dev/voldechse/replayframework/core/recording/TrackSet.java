package dev.voldechse.replayframework.core.recording;

import dev.voldechse.replayframework.adapter.CheckpointEncoder;
import dev.voldechse.replayframework.api.recording.ReplayBudget;
import dev.voldechse.replayframework.core.recording.WriterFailures.CorruptWriterException;
import dev.voldechse.replayframework.core.recording.WriterFailures.StorageWriteException;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpoint;
import dev.voldechse.replayframework.format.track.TrackDescriptor;
import dev.voldechse.replayframework.format.track.TrackKey;
import dev.voldechse.replayframework.format.track.TrackKind;
import dev.voldechse.replayframework.format.track.WorldDimension;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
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
final class TrackSet {
    private final Path workspace;
    private final String adapterId;
    private final ReplayBudget budget;
    private final WorldDimensions dimensions;
    private final Map<TrackKey, TrackWriter> tracks = new LinkedHashMap<>();
    /** The replay time of every checkpoint barrier, by ordinal. */
    private final List<Long> barrierTimes = new ArrayList<>();

    TrackSet(Path workspace, String adapterId, ReplayBudget budget, WorldDimensions dimensions) {
        this.workspace = Objects.requireNonNull(workspace, "workspace");
        this.adapterId = Objects.requireNonNull(adapterId, "adapterId");
        this.budget = Objects.requireNonNull(budget, "budget");
        this.dimensions = Objects.requireNonNull(dimensions, "dimensions");
    }

    /**
     * The track of a key, created on first use. A track created after
     * the first barrier gets seek points for the earlier barriers, so
     * all tracks share their checkpoint ordinals.
     */
    private TrackDescriptor descriptor(TrackKeys.Track track, int id) {
        if (track.key().kind() == TrackKind.WORLD) {
            String world = track.key().world().orElseThrow();
            WorldDimension dimension = dimensions.of(world).orElseThrow(() -> new CorruptWriterException(
                    new IllegalStateException("the server knows no dimension for the world " + world)));
            return track.key().describe(id, dimension);
        }
        return track.type()
                .map(type -> track.key().describe(id, track.label(), type))
                .orElseGet(() -> track.key().describe(id, track.label()));
    }

    TrackWriter track(TrackKeys.Track track) throws IOException {
        TrackWriter existing = tracks.get(track.key());
        if (existing != null) {
            return existing;
        }
        int id = tracks.size();
        TrackWriter created;
        try {
            created = new TrackWriter(descriptor(track, id), workspace, adapterId, budget);
            for (int ordinal = 0; ordinal < barrierTimes.size(); ordinal++) {
                created.writeBarrier(new ReplayCheckpoint(
                        ordinal, barrierTimes.get(ordinal), List.of()));
            }
        } catch (IllegalArgumentException formatFailure) {
            throw new CorruptWriterException(formatFailure);
        }
        tracks.put(track.key(), created);
        return created;
    }

    /**
     * Writes one checkpoint barrier. Each world track gets the scene frames
     * of its world, each state track the state of its subject, each block
     * state track the state of its world's blocks, and every other track a seek
     * point without a checkpoint. The frames the stream held in the barrier's
     * window follow the state they were captured over, so a checkpoint
     * describes its barrier and not the moment its state was read.
     *
     * <p>Every frame is stamped with the barrier's time and tick and numbered
     * within its track.</p>
     *
     * @return every frame that was written to a checkpoint
     */
    List<RawPacketFrame> writeBarrier(
            int ordinal,
            long elapsedNanos,
            long serverTick,
            List<RawPacketFrame> scene,
            List<CheckpointEncoder.SubjectState> subjects,
            List<CheckpointEncoder.BlockStates> blockStates,
            List<Folded> folded)
            throws IOException {
        Map<TrackKey, List<RawPacketFrame>> byTrack = new LinkedHashMap<>();
        for (RawPacketFrame frame : scene) {
            TrackKeys.Track track = TrackKeys.scene(frame.world());
            track(track);
            byTrack.computeIfAbsent(track.key(), ignored -> new ArrayList<>()).add(frame);
        }
        for (CheckpointEncoder.SubjectState state : subjects) {
            TrackKeys.Track track = TrackKeys.subject(state.subject());
            // A subject in a barrier is part of the recording at the barrier.
            track(track).enter(elapsedNanos);
            byTrack.computeIfAbsent(track.key(), ignored -> new ArrayList<>()).addAll(state.frames());
        }
        for (CheckpointEncoder.BlockStates blocks : blockStates) {
            if (blocks.frames().isEmpty()) {
                continue;
            }
            TrackKeys.Track track = TrackKeys.blockState(blocks.world());
            track(track);
            byTrack.computeIfAbsent(track.key(), ignored -> new ArrayList<>()).addAll(blocks.frames());
        }
        for (Folded window : folded) {
            track(window.track());
            byTrack.computeIfAbsent(window.track().key(), ignored -> new ArrayList<>()).addAll(window.frames());
        }
        List<RawPacketFrame> written = new ArrayList<>();
        try {
            for (Map.Entry<TrackKey, TrackWriter> entry : tracks.entrySet()) {
                List<RawPacketFrame> frames = byTrack.getOrDefault(entry.getKey(), List.of());
                List<RawPacketFrame> stamped = new ArrayList<>(frames.size());
                for (RawPacketFrame frame : frames) {
                    stamped.add(new RawPacketFrame(
                            elapsedNanos, serverTick, stamped.size(),
                            frame.phase(), frame.packetId(), frame.payload(), frame.world()));
                }
                entry.getValue().writeBarrier(new ReplayCheckpoint(ordinal, elapsedNanos, stamped));
                written.addAll(stamped);
            }
        } catch (IllegalArgumentException formatFailure) {
            throw new CorruptWriterException(formatFailure);
        }
        barrierTimes.add(elapsedNanos);
        return written;
    }

    /**
     * The frames a track's stream held in a barrier's window.
     *
     * @param track the track
     * @param frames the frames, in capture order
     */
    record Folded(TrackKeys.Track track, List<RawPacketFrame> frames) {
    }

    /** Notes that a subject became part of the recording or left it. */
    void presence(TrackKeys.Track track, boolean present, long elapsedNanos) throws IOException {
        TrackWriter writer = track(track);
        if (present) {
            writer.enter(elapsedNanos);
        } else {
            writer.leave(elapsedNanos);
        }
    }

    /** The checkpoint barriers written so far. */
    int barrierCount() {
        return barrierTimes.size();
    }

    /** Finishes the open segment of every track. */
    void finishAll() {
        tracks.values().forEach(TrackSet::finishSegment);
    }

    /** Aborts every track after a failure. */
    void abortAll(Throwable cause) {
        tracks.values().forEach(track -> track.abort(cause));
    }

    /** The sealed artifacts of every track, in order of their IDs. */
    List<TrackWriter.TrackArtifacts> artifacts() {
        return tracks.values().stream().map(TrackWriter::artifacts).toList();
    }

    /** Finishes the open segment of a track. */
    static void finishSegment(TrackWriter track) {
        try {
            track.finishOpenSegment();
        } catch (IOException exception) {
            throw new StorageWriteException(exception);
        } catch (IllegalArgumentException formatFailure) {
            throw new CorruptWriterException(formatFailure);
        }
    }
}
