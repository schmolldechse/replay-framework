package dev.voldechse.replayframework.core.playback;

import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.core.playback.buffer.PrefetchPlanner;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import dev.voldechse.replayframework.format.index.ReplayIndex;
import dev.voldechse.replayframework.format.index.SeekPoint;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.Function;

/**
 * The playback data of several tracks as one timeline.
 *
 * <p>All tracks of a replay share the manifest's barrier timeline. The
 * timeline seeks on that shared timeline and asks tracks for the checkpoint
 * of the same ordinal; each track resolves the ordinal through its own
 * anchors. Frames of all tracks are merged by time, server tick and
 * sequence, which are unique across tracks within a server tick.</p>
 */
final class MergedTrackData implements PlaybackTimeline.PlaybackData {

    private static final Comparator<RawPacketFrame> FRAME_ORDER =
            Comparator.comparingLong(RawPacketFrame::elapsedNanos)
                    .thenComparingLong(RawPacketFrame::serverTick)
                    .thenComparingInt(RawPacketFrame::sequence);

    private volatile List<Track> tracks;

    MergedTrackData(List<Track> tracks) {
        tracks(tracks);
    }

    /**
     * Replaces the tracks of the timeline, for example the world track when
     * the viewer watches another world. The next seek rebuilds the view from
     * the new tracks; requests already running finish with the old ones.
     */
    void tracks(List<Track> next) {
        List<Track> copy = List.copyOf(Objects.requireNonNull(next, "tracks"));
        if (copy.isEmpty()) {
            throw new IllegalArgumentException("at least one track is required");
        }
        tracks = copy;
    }

    @Override
    public CompletionStage<PlaybackTimeline.BufferProgress> ensureAvailable(
            Duration position, PlaybackSpeed speed, PrefetchPlanner.Direction direction) {
        List<CompletableFuture<PlaybackTimeline.BufferProgress>> loads = tracks.stream()
                .map(track -> track.data().ensureAvailable(position, speed, direction)
                        .toCompletableFuture())
                .toList();
        return CompletableFuture.allOf(loads.toArray(CompletableFuture[]::new))
                .thenApply(ignored -> combine(loads.stream().map(CompletableFuture::join).toList()));
    }

    @Override
    public CompletionStage<List<RawPacketFrame>> checkpointFrames(BarrierTimeline.Barrier barrier) {
        return merge(track -> track.data().checkpointFrames(track.anchor(barrier.ordinal())));
    }

    @Override
    public CompletionStage<List<RawPacketFrame>> framesBetween(
            Duration startInclusive, Duration endInclusive) {
        return merge(track -> track.data().framesBetween(startInclusive, endInclusive));
    }

    @Override
    public CompletionStage<List<RawPacketFrame>> framesAfter(
            BarrierTimeline.Barrier barrier, Duration endExclusive) {
        return merge(track -> track.data().framesAfter(
                track.anchor(barrier.ordinal()), endExclusive));
    }

    @Override
    public PlaybackTimeline.BufferProgress progress(Duration position) {
        return combine(tracks.stream().map(track -> track.data().progress(position)).toList());
    }

    @Override
    public void close() {
        RuntimeException failure = null;
        for (Track track : tracks) {
            try {
                track.data().close();
            } catch (RuntimeException closeFailure) {
                if (failure == null) {
                    failure = closeFailure;
                } else {
                    failure.addSuppressed(closeFailure);
                }
            }
        }
        if (failure != null) {
            throw failure;
        }
    }

    private CompletionStage<List<RawPacketFrame>> merge(
            Function<Track, CompletionStage<List<RawPacketFrame>>> read) {
        List<CompletableFuture<List<RawPacketFrame>>> reads;
        try {
            reads = tracks.stream().map(track -> read.apply(track).toCompletableFuture()).toList();
        } catch (RuntimeException failure) {
            return CompletableFuture.failedFuture(failure);
        }
        return CompletableFuture.allOf(reads.toArray(CompletableFuture[]::new))
                .thenApply(ignored -> {
                    if (reads.size() == 1) {
                        return reads.getFirst().join();
                    }
                    List<RawPacketFrame> frames = new ArrayList<>();
                    reads.forEach(part -> frames.addAll(part.join()));
                    frames.sort(FRAME_ORDER);
                    return List.copyOf(frames);
                });
    }

    /** The least buffered track decides how much the timeline has. */
    private static PlaybackTimeline.BufferProgress combine(
            List<PlaybackTimeline.BufferProgress> progress) {
        Duration behind = progress.stream()
                .map(PlaybackTimeline.BufferProgress::bufferedBehind)
                .min(Comparator.naturalOrder())
                .orElse(Duration.ZERO);
        Duration ahead = progress.stream()
                .map(PlaybackTimeline.BufferProgress::bufferedAhead)
                .min(Comparator.naturalOrder())
                .orElse(Duration.ZERO);
        boolean satisfied = progress.stream()
                .allMatch(PlaybackTimeline.BufferProgress::minimumResumeSatisfied);
        return new PlaybackTimeline.BufferProgress(behind, ahead, satisfied);
    }

    /** One track's own playback data, addressed by its own seek anchors. */
    interface TrackData {
        CompletionStage<PlaybackTimeline.BufferProgress> ensureAvailable(
                Duration position,
                PlaybackSpeed speed,
                PrefetchPlanner.Direction direction);

        CompletionStage<List<RawPacketFrame>> checkpointFrames(SeekPoint anchor);

        CompletionStage<List<RawPacketFrame>> framesBetween(
                Duration startInclusive,
                Duration endInclusive);

        default CompletionStage<List<RawPacketFrame>> framesAfter(
                SeekPoint anchor,
                Duration endExclusive) {
            return framesBetween(
                    Duration.ofNanos(anchor.elapsedNanos()), endExclusive);
        }

        PlaybackTimeline.BufferProgress progress(Duration position);

        void close();
    }

    /**
     * One track of the timeline.
     *
     * @param data the track's own playback data
     * @param anchors the track's checkpoint seek point per checkpoint ordinal
     */
    record Track(TrackData data, Map<Integer, SeekPoint> anchors) {

        Track {
            Objects.requireNonNull(data, "data");
            anchors = Map.copyOf(Objects.requireNonNull(anchors, "anchors"));
        }

        /** Creates a track whose anchors are the seek points of its index. */
        static Track of(TrackData data, ReplayIndex index) {
            Map<Integer, SeekPoint> anchors = new HashMap<>();
            for (SeekPoint point : index.points()) {
                anchors.putIfAbsent(point.checkpointOrdinal(), point);
            }
            return new Track(data, anchors);
        }

        SeekPoint anchor(BarrierTimeline.Barrier barrier) {
            return anchor(barrier.ordinal());
        }

        SeekPoint anchor(int ordinal) {
            SeekPoint anchor = anchors.get(ordinal);
            if (anchor == null) {
                throw new IllegalStateException("track has no checkpoint " + ordinal);
            }
            return anchor;
        }
    }
}
