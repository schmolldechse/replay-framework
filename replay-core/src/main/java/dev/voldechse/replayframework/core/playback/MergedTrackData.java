package dev.voldechse.replayframework.core.playback;

import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.core.playback.buffer.PrefetchPlanner;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpoint;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.Function;

/**
 * The playback data of several tracks as one timeline.
 *
 * <p>All tracks of a replay share the manifest's barrier timeline. The
 * timeline seeks on that shared timeline and asks every track for the same
 * barrier. Frames of all tracks are merged by time, server tick and
 * sequence, which are unique across tracks within a server tick.</p>
 */
final class MergedTrackData implements PlaybackTimeline.PlaybackData {

    private static final Comparator<RawPacketFrame> FRAME_ORDER =
            Comparator.comparingLong(RawPacketFrame::elapsedNanos)
                    .thenComparingLong(RawPacketFrame::serverTick)
                    .thenComparingInt(RawPacketFrame::sequence);

    private volatile List<TrackData> tracks;

    MergedTrackData(List<TrackData> tracks) {
        tracks(tracks);
    }

    /**
     * Replaces the tracks of the timeline, for example the world track when
     * the viewer watches another world. The next seek rebuilds the view from
     * the new tracks; requests already running finish with the old ones.
     */
    void tracks(List<TrackData> next) {
        List<TrackData> copy = List.copyOf(Objects.requireNonNull(next, "tracks"));
        if (copy.isEmpty()) {
            throw new IllegalArgumentException("at least one track is required");
        }
        tracks = copy;
    }

    @Override
    public CompletionStage<PlaybackTimeline.BufferProgress> ensureAvailable(
            Duration position, PlaybackSpeed speed, PrefetchPlanner.Direction direction) {
        List<CompletableFuture<PlaybackTimeline.BufferProgress>> loads = tracks.stream()
                .map(track -> track.ensureAvailable(position, speed, direction)
                        .toCompletableFuture())
                .toList();
        return CompletableFuture.allOf(loads.toArray(CompletableFuture[]::new))
                .thenApply(ignored -> combine(loads.stream().map(CompletableFuture::join).toList()));
    }

    /**
     * What restores the tracks together: the state of each in the order of the
     * tracks, then what was captured meanwhile in any of them. A window may
     * refer to the state of another track, such as the spawn of a player to
     * its profile.
     */
    @Override
    public CompletionStage<List<RawPacketFrame>> checkpointFrames(BarrierTimeline.Barrier barrier) {
        return read(track -> track.checkpoint(barrier)).thenApply(checkpoints -> {
            List<RawPacketFrame> frames = new ArrayList<>();
            checkpoints.forEach(checkpoint -> checkpoint.state().forEach(part -> frames.addAll(part.frames())));
            frames.addAll(inOrder(checkpoints.stream().map(ReplayCheckpoint::window).toList()));
            return List.copyOf(frames);
        });
    }

    @Override
    public CompletionStage<List<RawPacketFrame>> framesBetween(
            Duration startInclusive, Duration endInclusive) {
        return read(track -> track.framesBetween(startInclusive, endInclusive)).thenApply(MergedTrackData::inOrder);
    }

    @Override
    public CompletionStage<List<RawPacketFrame>> framesAfter(
            BarrierTimeline.Barrier barrier, Duration endExclusive) {
        return read(track -> track.framesAfter(barrier, endExclusive)).thenApply(MergedTrackData::inOrder);
    }

    @Override
    public PlaybackTimeline.BufferProgress progress(Duration position) {
        return combine(tracks.stream().map(track -> track.progress(position)).toList());
    }

    @Override
    public void close() {
        RuntimeException failure = null;
        for (TrackData track : tracks) {
            try {
                track.close();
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

    /** Reads every track; the results have the order of the tracks. */
    private <T> CompletionStage<List<T>> read(Function<TrackData, CompletionStage<T>> read) {
        List<CompletableFuture<T>> reads;
        try {
            reads = tracks.stream().map(track -> read.apply(track).toCompletableFuture()).toList();
        } catch (RuntimeException failure) {
            return CompletableFuture.failedFuture(failure);
        }
        return CompletableFuture.allOf(reads.toArray(CompletableFuture[]::new))
                .thenApply(ignored -> reads.stream().map(CompletableFuture::join).toList());
    }

    /** The frames of all parts in capture order; each part is in that order already. */
    private static List<RawPacketFrame> inOrder(List<List<RawPacketFrame>> parts) {
        if (parts.size() == 1) {
            return parts.getFirst();
        }
        List<RawPacketFrame> frames = new ArrayList<>();
        parts.forEach(frames::addAll);
        frames.sort(FRAME_ORDER);
        return List.copyOf(frames);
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

    /** What playback reads of one track. Barriers are those the tracks of the replay share. */
    interface TrackData {
        CompletionStage<PlaybackTimeline.BufferProgress> ensureAvailable(
                Duration position,
                PlaybackSpeed speed,
                PrefetchPlanner.Direction direction);

        /** What restores the track at a barrier; empty when the track had nothing there. */
        CompletionStage<ReplayCheckpoint> checkpoint(BarrierTimeline.Barrier barrier);

        CompletionStage<List<RawPacketFrame>> framesBetween(
                Duration startInclusive,
                Duration endInclusive);

        /** The frames that follow a barrier, up to a time. */
        CompletionStage<List<RawPacketFrame>> framesAfter(BarrierTimeline.Barrier barrier, Duration endExclusive);

        PlaybackTimeline.BufferProgress progress(Duration position);

        void close();
    }
}
