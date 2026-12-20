package dev.voldechse.replayframework.core.playback;

import dev.voldechse.replayframework.adapter.playback.SubjectStateDecoder;
import dev.voldechse.replayframework.api.playback.RecordedEntity;
import dev.voldechse.replayframework.api.playback.RecordedSubject;
import dev.voldechse.replayframework.api.playback.SubjectState;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import dev.voldechse.replayframework.format.index.ReplayIndex;
import dev.voldechse.replayframework.format.index.SeekPoint;
import dev.voldechse.replayframework.format.track.Presence;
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
 * The subject state tracks of one playback, opened when a subject's state is
 * first asked for and closed with the playback.
 *
 * <p>A state is the checkpoint of the subject's track at the barrier the
 * playback position lies after, followed by the track's frames up to the
 * position. A subject is only part of the state while the recording kept it:
 * at a position outside every interval of the track's presence there is no
 * state, and within an interval only what the recording wrote since the
 * interval began counts.</p>
 */
final class SubjectStateTracks implements AutoCloseable {

    private final Map<TrackKey, SubjectStateTrack> tracks;
    private final BarrierTimeline barriers;
    private final long durationNanos;
    private final SubjectStateDecoder decoder;
    private final Function<TrackSpec, CompletionStage<MergedTrackData.Track>> opener;
    private final Map<Integer, CompletableFuture<MergedTrackData.Track>> open = new ConcurrentHashMap<>();
    private final Map<Integer, CachedCheckpoint> checkpoints = new ConcurrentHashMap<>();
    private final Map<Integer, CachedState> states = new ConcurrentHashMap<>();
    private volatile boolean closed;

    /**
     * @param tracks the replay's tracks; only subject state tracks are indexed
     * @param reference the index the playback seeks on
     * @param durationNanos the replay duration
     * @param decoder decodes subject state frames
     * @param opener opens a track's playback data
     */
    SubjectStateTracks(
            List<TrackSpec> tracks,
            ReplayIndex reference,
            long durationNanos,
            SubjectStateDecoder decoder,
            Function<TrackSpec, CompletionStage<MergedTrackData.Track>> opener) {
        this(tracks, BarrierTimeline.from(reference), durationNanos, decoder, opener);
    }

    SubjectStateTracks(
            List<TrackSpec> tracks,
            BarrierTimeline barriers,
            long durationNanos,
            SubjectStateDecoder decoder,
            Function<TrackSpec, CompletionStage<MergedTrackData.Track>> opener) {
        Map<TrackKey, SubjectStateTrack> subjects = new LinkedHashMap<>();
        for (TrackSpec track : tracks) {
            if (track instanceof SubjectStateTrack subject) {
                subjects.put(track.key(), subject);
            }
        }
        this.tracks = subjects;
        this.barriers = Objects.requireNonNull(barriers, "barriers");
        this.durationNanos = durationNanos;
        this.decoder = Objects.requireNonNull(decoder, "decoder");
        this.opener = Objects.requireNonNull(opener, "opener");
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
        SubjectStateTrack track = tracks.get(TrackKey.subject(wanted));
        if (track == null) {
            return CompletableFuture.completedFuture(Optional.empty());
        }
        Optional<Presence> presence = track.presenceAt(position.toNanos());
        if (presence.isEmpty()) {
            return CompletableFuture.completedFuture(Optional.empty());
        }
        int trackId = track.id().value();
        long since = presence.get().fromNanos();
        return read(track, position, since).thenApply(read ->
                decode(trackId, read.ordinal(), since, subject, read.checkpoint(), read.after()));
    }

    private CompletionStage<Read> read(SubjectStateTrack track, Duration position, long since) {
        BarrierTimeline.Barrier barrier = barriers.seekFloor(position)
                .orElseThrow(() -> new IllegalStateException("replay has no checkpoint before " + position));
        long end = Math.min(position.toNanos() + 1L, durationNanos + 1L);
        int ordinal = barrier.ordinal();
        return open(track).thenCompose(data -> {
            SeekPoint anchor = data.anchor(barrier.ordinal());
            CompletionStage<List<RawPacketFrame>> checkpoint = barrier.elapsedNanos() < since
                    ? CompletableFuture.completedFuture(List.of())
                    : checkpoint(track.id().value(), ordinal, data, anchor);
            CompletionStage<List<RawPacketFrame>> deltas = data.data().framesAfter(anchor, Duration.ofNanos(end));
            return checkpoint.thenCombine(deltas, (base, after) -> new Read(
                    ordinal, base, after.stream().filter(frame -> frame.elapsedNanos() >= since).toList()));
        });
    }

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
        Optional<SubjectState> state = decoder.decodeState(subject, frames);
        states.put(trackId, new CachedState(ordinal, since, after.size(), state));
        return state;
    }

    private record Read(int ordinal, List<RawPacketFrame> checkpoint, List<RawPacketFrame> after) {
    }

    private record CachedCheckpoint(int ordinal, CompletableFuture<List<RawPacketFrame>> frames) {
    }

    private record CachedState(int ordinal, long since, int frames, Optional<SubjectState> state) {
    }

    /** Adds the subject state track to an entity, when the recording has one for it. */
    RecordedEntity withSubject(RecordedEntity entity) {
        for (SubjectStateTrack track : tracks.values()) {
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
    }

    private CompletableFuture<MergedTrackData.Track> open(SubjectStateTrack track) {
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
