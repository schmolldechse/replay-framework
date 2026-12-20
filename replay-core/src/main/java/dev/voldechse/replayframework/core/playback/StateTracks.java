package dev.voldechse.replayframework.core.playback;

import dev.voldechse.replayframework.adapter.playback.StateDecoder;
import dev.voldechse.replayframework.api.playback.RecordedSubject;
import dev.voldechse.replayframework.api.playback.SubjectState;
import dev.voldechse.replayframework.api.recording.BlockPosition;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.index.ReplayIndex;
import dev.voldechse.replayframework.format.index.SeekPoint;
import dev.voldechse.replayframework.format.track.BlockStateTrack;
import dev.voldechse.replayframework.format.track.SubjectStateTrack;
import dev.voldechse.replayframework.format.track.TrackKey;
import dev.voldechse.replayframework.format.track.TrackSpec;
import dev.voldechse.replayframework.format.track.TrackSubject;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * The state tracks of one playback, opened when a subject's or a block's
 * state is first asked for and closed with the playback.
 *
 * <p>A state is the checkpoint of the subject's track at the barrier the
 * playback position lies after, followed by the track's frames up to the
 * position. The bridge turns these frames into the version-neutral state.
 * A subject is only part of the state while the recording kept it: at a
 * position outside every interval of the track's presence there is no state,
 * and within an interval only what the recording wrote since the interval
 * began counts.
 * A block's state is read the same way from the block state track of its
 * world, which holds the blocks of that world.</p>
 *
 * <p>Integrations ask for a state often, for example to follow it in a menu.
 * Each track therefore keeps the checkpoint of its last barrier and its last
 * decoded state; a query whose barrier and frames are unchanged returns that
 * state without reading the checkpoint or decoding again.</p>
 */
final class StateTracks implements AutoCloseable {

    /** The subject state tracks by key. */
    private final Map<TrackKey, SubjectStateTrack> subjectTracks;
    /** The block state tracks by key. */
    private final Map<TrackKey, BlockStateTrack> blockTracks;
    private final ReplayIndex reference;
    private final long durationNanos;
    private final StateDecoder bridge;
    private final Function<TrackSpec, CompletionStage<MergedTrackData.Track>> opener;
    private final Map<Integer, CompletableFuture<MergedTrackData.Track>> open = new ConcurrentHashMap<>();
    private final Map<Integer, CachedCheckpoint> checkpoints = new ConcurrentHashMap<>();
    private final Map<Integer, CachedState> states = new ConcurrentHashMap<>();
    private final Map<Integer, CachedBlocks> blocks = new ConcurrentHashMap<>();
    private volatile boolean closed;

    /**
     * @param tracks the replay's tracks; subject and block state tracks are indexed separately
     * @param reference the index the playback seeks on; its checkpoint
     *                  ordinals are those of every track
     * @param durationNanos the replay duration
     * @param bridge decodes state frames
     * @param opener opens a track's playback data
     */
    StateTracks(
            List<TrackSpec> tracks,
            ReplayIndex reference,
            long durationNanos,
            StateDecoder bridge,
            Function<TrackSpec, CompletionStage<MergedTrackData.Track>> opener) {
        Map<TrackKey, SubjectStateTrack> subjects = new LinkedHashMap<>();
        Map<TrackKey, BlockStateTrack> blocksByWorld = new LinkedHashMap<>();
        for (TrackSpec track : tracks) {
            if (track instanceof SubjectStateTrack subject) {
                subjects.put(track.key(), subject);
            } else if (track instanceof BlockStateTrack block) {
                blocksByWorld.put(track.key(), block);
            }
        }
        this.subjectTracks = subjects;
        this.blockTracks = blocksByWorld;
        this.reference = Objects.requireNonNull(reference, "reference");
        this.durationNanos = durationNanos;
        this.bridge = Objects.requireNonNull(bridge, "bridge");
        this.opener = Objects.requireNonNull(opener, "opener");
    }

    /** No state tracks; for playbacks built without them. */
    static StateTracks none(StateDecoder bridge) {
        return new StateTracks(List.of(), ReplayIndex.of(List.of(new SeekPoint(0L, 0, 0, 0L, false)), List.of()), 0L,
                bridge, track -> CompletableFuture.failedFuture(new IllegalStateException("no tracks")));
    }

    /** The state of a subject at a playback position. */
    CompletionStage<Optional<SubjectState>> state(RecordedSubject subject, Duration position) {
        Objects.requireNonNull(subject, "subject");
        Objects.requireNonNull(position, "position");
        if (closed) {
            return CompletableFuture.failedFuture(new IllegalStateException("playback is closed"));
        }
        TrackSubject wanted = new TrackSubject(
                subject.kind() == RecordedSubject.Kind.PLAYER
                        ? TrackSubject.Kind.PLAYER
                        : TrackSubject.Kind.ENTITY,
                subject.id());
        SubjectStateTrack track = subjectTracks.get(TrackKey.subject(wanted));
        if (track == null) {
            return CompletableFuture.completedFuture(Optional.empty());
        }
        Optional<dev.voldechse.replayframework.format.track.Presence> presence =
                track.presenceAt(position.toNanos());
        if (presence.isEmpty()) {
            return CompletableFuture.completedFuture(Optional.empty());
        }
        int trackId = track.id().value();
        long since = presence.get().fromNanos();
        return read(track, position, since).thenApply(read ->
                decode(trackId, read.ordinal(), since, subject, read.checkpoint(), read.after()));
    }

    /**
     * The state of a block at a playback position, such as the contents of a
     * chest. Empty when the recording has no such block there.
     */
    CompletionStage<Optional<SubjectState>> block(String world, BlockPosition block, Duration position) {
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(block, "block");
        Objects.requireNonNull(position, "position");
        if (closed) {
            return CompletableFuture.failedFuture(new IllegalStateException("playback is closed"));
        }
        BlockStateTrack track = blockTracks.get(TrackKey.blockState(world));
        if (track == null) {
            return CompletableFuture.completedFuture(Optional.empty());
        }
        int trackId = track.id().value();
        return read(track, position, 0L).thenApply(read -> {
            CachedBlocks cached = blocks.compute(trackId, (id, previous) ->
                    previous != null && previous.ordinal() == read.ordinal() && previous.frames() == read.after().size()
                            ? previous
                            : new CachedBlocks(read.ordinal(), read.after().size(), new ConcurrentHashMap<>()));
            return cached.states().computeIfAbsent(block, wanted -> bridge.decodeBlock(wanted, read.all()));
        });
    }

    /**
     * The checkpoint of a track at the barrier before a position and its frames up to the position,
     * as far as they are not older than {@code since}.
     */
    private CompletionStage<Read> read(TrackSpec track, Duration position, long since) {
        SeekPoint barrier = reference.seekFloor(position)
                .orElseThrow(() -> new IllegalStateException("replay has no checkpoint before " + position));
        long end = Math.min(position.toNanos() + 1L, durationNanos + 1L);
        int ordinal = barrier.checkpointOrdinal();
        return open(track).thenCompose(data -> {
            SeekPoint anchor = data.anchor(barrier);
            // A checkpoint taken before the interval began holds no state of this stretch.
            CompletionStage<List<RawPacketFrame>> checkpoint = barrier.elapsedNanos() < since
                    ? CompletableFuture.completedFuture(List.<RawPacketFrame>of())
                    : checkpoint(track.id().value(), ordinal, data, anchor);
            CompletionStage<List<RawPacketFrame>> deltas = data.data().framesAfter(anchor, Duration.ofNanos(end));
            return checkpoint.thenCombine(deltas, (base, after) -> new Read(
                    ordinal, base, after.stream().filter(frame -> frame.elapsedNanos() >= since).toList()));
        });
    }

    /** A track read up to a position. */
    private record Read(int ordinal, List<RawPacketFrame> checkpoint, List<RawPacketFrame> after) {
        List<RawPacketFrame> all() {
            List<RawPacketFrame> frames = new ArrayList<>(checkpoint.size() + after.size());
            frames.addAll(checkpoint);
            frames.addAll(after);
            return frames;
        }
    }

    /** The checkpoint frames of a track at a barrier, read once per barrier. */
    private CompletionStage<List<RawPacketFrame>> checkpoint(
            int trackId, int ordinal, MergedTrackData.Track data, SeekPoint anchor) {
        CachedCheckpoint cached = checkpoints.get(trackId);
        if (cached != null && cached.ordinal() == ordinal && !cached.frames().isCompletedExceptionally()) {
            return cached.frames();
        }
        CompletableFuture<List<RawPacketFrame>> frames =
                data.data().checkpointFrames(anchor).toCompletableFuture();
        checkpoints.put(trackId, new CachedCheckpoint(ordinal, frames));
        return frames;
    }

    /**
     * Decodes the state, unless the frames since the barrier are the same as
     * at the last query. Frames after a barrier only grow with the position,
     * so the same barrier and the same number of frames mean the same state.
     */
    private Optional<SubjectState> decode(
            int trackId, int ordinal, long since, RecordedSubject subject,
            List<RawPacketFrame> base, List<RawPacketFrame> after) {
        CachedState cached = states.get(trackId);
        if (cached != null && cached.ordinal() == ordinal && cached.since() == since
                && cached.frames() == after.size()) {
            return cached.state();
        }
        List<RawPacketFrame> frames = new ArrayList<>(base.size() + after.size());
        frames.addAll(base);
        frames.addAll(after);
        Optional<SubjectState> state = bridge.decodeState(subject, frames);
        states.put(trackId, new CachedState(ordinal, since, after.size(), state));
        return state;
    }

    /** The checkpoint of a track at the barrier with this ordinal. */
    private record CachedCheckpoint(int ordinal, CompletableFuture<List<RawPacketFrame>> frames) {
    }

    /** The state decoded from a barrier's checkpoint and this many frames after it, in the interval since a time. */
    private record CachedState(int ordinal, long since, int frames, Optional<SubjectState> state) {
    }

    /** The block states decoded so far from a barrier's checkpoint and this many frames after it. */
    private record CachedBlocks(int ordinal, int frames, Map<BlockPosition, Optional<SubjectState>> states) {
    }

    /** Adds the state track subject to an entity, when the recording has one for it. */
    dev.voldechse.replayframework.api.playback.RecordedEntity withSubject(
            dev.voldechse.replayframework.api.playback.RecordedEntity entity) {
        for (SubjectStateTrack track : subjectTracks.values()) {
            TrackSubject subject = track.subject().id();
            if (subject.id().equals(entity.id())) {
                return entity.withSubject(Optional.of(new RecordedSubject(
                        subject.kind() == TrackSubject.Kind.PLAYER
                                ? RecordedSubject.Kind.PLAYER
                                : RecordedSubject.Kind.ENTITY,
                        subject.id())));
            }
        }
        return entity;
    }

    @Override
    public void close() {
        closed = true;
        open.values().forEach(track -> track.thenAccept(opened -> opened.data().close()));
        open.clear();
        checkpoints.clear();
        states.clear();
        blocks.clear();
    }

    private CompletableFuture<MergedTrackData.Track> open(TrackSpec track) {
        return open.computeIfAbsent(track.id().value(), ignored -> {
            CompletableFuture<MergedTrackData.Track> opening = opener.apply(track).toCompletableFuture();
            opening.whenComplete((opened, failure) -> {
                if (failure != null) {
                    open.remove(track.id().value(), opening);
                }
            });
            return opening;
        });
    }
}
