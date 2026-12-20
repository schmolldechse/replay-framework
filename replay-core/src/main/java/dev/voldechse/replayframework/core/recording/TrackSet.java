package dev.voldechse.replayframework.core.recording;

import dev.voldechse.replayframework.adapter.BarrierCheckpointResult;
import dev.voldechse.replayframework.api.recording.ReplayBudget;
import dev.voldechse.replayframework.core.recording.WriterFailures.CorruptWriterException;
import dev.voldechse.replayframework.core.recording.WriterFailures.StorageWriteException;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpoint;
import dev.voldechse.replayframework.format.track.BlockStateTrack;
import dev.voldechse.replayframework.format.track.GlobalTrack;
import dev.voldechse.replayframework.format.track.SubjectStateTrack;
import dev.voldechse.replayframework.format.track.SubjectStateTrack;
import dev.voldechse.replayframework.format.track.TrackId;
import dev.voldechse.replayframework.format.track.TrackKey;
import dev.voldechse.replayframework.format.track.TrackSpec;
import dev.voldechse.replayframework.format.track.WorldTrack;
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
     * Builds the typed specification of a draft. Each variant owns the
     * metadata and validation of its track type.
     */
    private TrackSpec spec(TrackDraft draft, int id) {
        TrackId trackId = new TrackId(id);
        return switch (draft) {
            case TrackDraft.Global ignored -> new GlobalTrack(trackId);
            case TrackDraft.World world -> new WorldTrack(
                    trackId,
                    world.world(),
                    dimensions.of(world.world()).orElseThrow(() -> new CorruptWriterException(
                            new IllegalStateException(
                                    "the server knows no dimension for the world " + world.world()))));
            case TrackDraft.Subject subject -> new SubjectStateTrack(trackId, subject.subject(), List.of());
            case TrackDraft.BlockState block -> new BlockStateTrack(trackId, block.world());
        };
    }

    TrackWriter track(TrackDraft draft) throws IOException {
        TrackKey key = draft.key();
        TrackWriter existing = tracks.get(key);
        if (existing != null) {
            return existing;
        }
        int id = tracks.size();
        TrackWriter created;
        try {
            created = new TrackWriter(spec(draft, id), workspace, adapterId, budget);
            for (int ordinal = 0; ordinal < barrierTimes.size(); ordinal++) {
                created.writeBarrier(new ReplayCheckpoint(
                        ordinal, barrierTimes.get(ordinal), List.of()));
            }
        } catch (IllegalArgumentException formatFailure) {
            throw new CorruptWriterException(formatFailure);
        }
        tracks.put(key, created);
        return created;
    }

    /**
     * Writes one checkpoint barrier. Each track receives its own frames; a
     * track without content at the barrier still gets its seek point. The
     * frames the stream held in the barrier's window follow the state they
     * were captured over, so a checkpoint describes its barrier and not the
     * moment its state was read.
     *
     * @return every frame that was written to a checkpoint
     */
    List<RawPacketFrame> writeBarrier(
            int ordinal,
            long elapsedNanos,
            long serverTick,
            Map<TrackKey, BarrierCheckpointResult.Contribution> contributions,
            List<Folded> folded)
            throws IOException {
        Map<TrackKey, List<RawPacketFrame>> byTrack = new LinkedHashMap<>();
        for (Map.Entry<TrackKey, BarrierCheckpointResult.Contribution> entry : contributions.entrySet()) {
            TrackKey key = entry.getKey();
            BarrierCheckpointResult.Contribution contribution = entry.getValue();
            List<RawPacketFrame> frames = switch (contribution) {
                case BarrierCheckpointResult.Scene scene -> scene.frames();
                case BarrierCheckpointResult.Subject subject -> subject.frames();
                case BarrierCheckpointResult.BlockState blocks -> blocks.frames();
            };
            TrackWriter writer = tracks.get(key);
            if (writer == null) {
                if (frames.isEmpty()) {
                    // A task without content does not create a track.
                    continue;
                }
                writer = track(draftFor(contribution));
            }
            if (writer.spec() instanceof SubjectStateTrack && !frames.isEmpty()) {
                // A subject with checkpoint content is part of the recording at the barrier.
                writer.enter(elapsedNanos);
            }
            byTrack.computeIfAbsent(key, ignored -> new ArrayList<>()).addAll(frames);
        }
        for (Folded window : folded) {
            track(window.draft());
            byTrack.computeIfAbsent(window.draft().key(), ignored -> new ArrayList<>())
                    .addAll(window.frames());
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

    private static TrackDraft draftFor(BarrierCheckpointResult.Contribution contribution) {
        return switch (contribution) {
            case BarrierCheckpointResult.Scene scene -> switch (scene.key()) {
                case TrackKey.Global ignored -> new TrackDraft.Global();
                case TrackKey.World world -> new TrackDraft.World(world.world());
                default -> throw new IllegalArgumentException("scene contribution needs a scene key");
            };
            case BarrierCheckpointResult.Subject subject -> TrackKeys.subject(subject.subject());
            case BarrierCheckpointResult.BlockState blocks -> {
                if (blocks.key() instanceof TrackKey.BlockState key) {
                    yield new TrackDraft.BlockState(key.world());
                }
                throw new IllegalArgumentException("block state contribution needs a block state key");
            }
        };
    }

    /** The specifications of all tracks created so far, in ID order. */
    List<TrackSpec> specs() {
        return tracks.values().stream().map(TrackWriter::spec).toList();
    }

    /**
     * The frames a track's stream held in a barrier's window.
     *
     * @param draft the track draft
     * @param frames the frames, in capture order
     */
    record Folded(TrackDraft draft, List<RawPacketFrame> frames) {
    }

    /** Notes that a subject became part of the recording or left it. */
    void presence(TrackDraft.Subject subjectDraft, boolean present, long elapsedNanos) throws IOException {
        TrackWriter writer = track(subjectDraft);
        if (present) {
            writer.enter(elapsedNanos);
        } else {
            writer.leave(elapsedNanos);
        }
    }

    /** The checkpoint barriers written so far, shared by every track. */
    dev.voldechse.replayframework.format.index.BarrierTimeline barrierTimeline() {
        return dev.voldechse.replayframework.format.index.BarrierTimeline.ofTimes(barrierTimes);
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
