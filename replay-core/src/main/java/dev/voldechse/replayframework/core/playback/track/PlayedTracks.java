package dev.voldechse.replayframework.core.playback.track;

import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.core.async.Parallel;
import dev.voldechse.replayframework.core.playback.buffer.BufferWindow;
import dev.voldechse.replayframework.core.playback.buffer.SegmentFrames;
import dev.voldechse.replayframework.core.playback.timeline.PlaybackData;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpoint;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

/**
 * The tracks a playback plays, as one.
 *
 * <p>All tracks of a replay share its barriers, so the playback seeks on one
 * timeline and asks every track for the same barrier. Frames are merged in
 * the order they were captured in, which is unique across tracks.</p>
 */
final class PlayedTracks implements PlaybackData {

    private List<Track> tracks = List.of();

    /** Plays other tracks from now on, in the order their states restore a scene, and closes those left out. */
    void play(List<Track> next) {
        List<Track> before = tracks;
        tracks = List.copyOf(next);
        before.stream().filter(track -> !tracks.contains(track)).forEach(Track::close);
    }

    @Override
    public void move(long positionNanos, PlaybackSpeed speed) {
        tracks.forEach(track -> track.move(positionNanos, speed));
    }

    @Override
    public boolean holds(long startNanos, long endNanos) {
        boolean complete = true;
        for (Track track : tracks) {
            // Every track is asked, so all that is missing is loaded at once.
            complete &= track.holds(startNanos, endNanos);
        }
        return complete;
    }

    @Override
    public List<RawPacketFrame> framesBetween(long startNanos, long endNanos) {
        return inOrder(tracks.stream().map(track -> track.framesBetween(startNanos, endNanos)).toList());
    }

    /** The least covered track decides. */
    @Override
    public BufferWindow window(long positionNanos) {
        return tracks.stream().map(track -> track.window(positionNanos))
                .reduce(BufferWindow::and)
                .orElseGet(() -> new BufferWindow(positionNanos, positionNanos));
    }

    /**
     * The state of each track in the order of the tracks, then what was
     * captured meanwhile in any of them. A window may refer to the state of
     * another track, such as the spawn of a player to its profile.
     */
    @Override
    public Callable<Excerpt> restore(BarrierTimeline.Barrier barrier, long endNanos) {
        List<Callable<Restored>> readings = tracks.stream().map(track -> track.restore(barrier, endNanos)).toList();
        return () -> {
            List<Restored> read = all(readings);
            List<RawPacketFrame> checkpoint = new ArrayList<>();
            read.forEach(track -> track.checkpoint().state().forEach(part -> checkpoint.addAll(part.frames())));
            checkpoint.addAll(inOrder(read.stream().map(track -> track.checkpoint().window()).toList()));
            return new Excerpt(checkpoint, inOrder(read.stream().map(Restored::frames).toList()),
                    () -> read.forEach(track -> track.keep().run()));
        };
    }

    @Override
    public Callable<Excerpt> read(long startNanos, long endNanos) {
        List<Callable<Excerpt>> readings = tracks.stream().map(track -> track.read(startNanos, endNanos)).toList();
        return () -> {
            List<Excerpt> read = all(readings);
            return new Excerpt(List.of(), inOrder(read.stream().map(Excerpt::frames).toList()),
                    () -> read.forEach(track -> track.keep().run()));
        };
    }

    @Override
    public void close() {
        play(List.of());
    }

    private static <T> List<T> all(List<Callable<T>> readings) throws Exception {
        return Parallel.map(readings, Math.max(1, readings.size()), reading -> {
            try {
                return reading.call();
            } catch (IOException | RuntimeException failure) {
                throw failure;
            } catch (Exception impossible) {
                throw new IOException(impossible);
            }
        });
    }

    /** The frames of all parts in capture order; each part is in that order already. */
    private static List<RawPacketFrame> inOrder(List<List<RawPacketFrame>> parts) {
        List<List<RawPacketFrame>> filled = parts.stream().filter(part -> !part.isEmpty()).toList();
        if (filled.size() <= 1) {
            return filled.isEmpty() ? List.of() : filled.getFirst();
        }
        List<RawPacketFrame> frames = new ArrayList<>();
        filled.forEach(frames::addAll);
        frames.sort(SegmentFrames.CAPTURE_ORDER);
        return frames;
    }

    /** One played track; like all of them, it belongs to the thread of the playback. */
    public interface Track {
        void move(long positionNanos, PlaybackSpeed speed);

        boolean holds(long startNanos, long endNanos);

        List<RawPacketFrame> framesBetween(long startNanos, long endNanos);

        BufferWindow window(long positionNanos);

        Callable<Restored> restore(BarrierTimeline.Barrier barrier, long endNanos);

        Callable<Excerpt> read(long startNanos, long endNanos);

        void close();
    }

    /**
     * What restores one track.
     *
     * @param checkpoint its checkpoint; empty when it had nothing at the barrier
     * @param frames the frames after the barrier
     * @param keep takes what had to be loaded into memory
     */
    record Restored(ReplayCheckpoint checkpoint, List<RawPacketFrame> frames, Runnable keep) {
    }
}
