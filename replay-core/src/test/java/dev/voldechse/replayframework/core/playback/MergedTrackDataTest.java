package dev.voldechse.replayframework.core.playback;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.core.playback.buffer.PrefetchPlanner;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpoint;
import dev.voldechse.replayframework.format.checkpoint.StatePart;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import org.junit.jupiter.api.Test;

class MergedTrackDataTest {

    @Test
    void asksEveryTrackForTheSameBarrier() {
        BarrierTimeline.Barrier barrier = new BarrierTimeline.Barrier(1, 5L);
        FakeTrack global = new FakeTrack(List.of(), List.of());
        FakeTrack world = new FakeTrack(List.of(), List.of());
        MergedTrackData data = data(global, world);

        data.checkpointFrames(barrier).toCompletableFuture().join();
        data.framesAfter(barrier, Duration.ofNanos(10L)).toCompletableFuture().join();

        for (FakeTrack track : List.of(global, world)) {
            assertEquals(barrier, track.requestedCheckpoint);
            assertEquals(barrier, track.requestedAfter);
        }
    }

    /**
     * A player's spawn needs the profile the global track holds. When the
     * player joined while the checkpoint was read, both are in the windows,
     * and when only the spawn is, the profile is in the state.
     */
    @Test
    void restoresTheStateOfEveryTrackBeforeAnythingCapturedMeanwhile() {
        FakeTrack global = new FakeTrack(List.of(packet(1), packet(2)), List.of());
        global.window = List.of(frame(20L, 7));
        FakeTrack world = new FakeTrack(List.of(packet(3)), List.of());
        world.window = List.of(frame(10L, 6), frame(20L, 8));

        List<RawPacketFrame> frames = data(global, world)
                .checkpointFrames(new BarrierTimeline.Barrier(0, 0L)).toCompletableFuture().join();

        assertEquals(List.of(packet(1), packet(2), packet(3), frame(10L, 6), frame(20L, 7), frame(20L, 8)), frames);
    }

    private static RawPacketFrame packet(int packetId) {
        return RawPacketFrame.untimed(packetId, PacketPayload.copyOf(new byte[0]));
    }

    @Test
    void mergesFramesOfAllTracksInCaptureOrder() {
        FakeTrack global = new FakeTrack(List.of(), List.of(frame(20L, 1), frame(30L, 0)));
        FakeTrack world = new FakeTrack(List.of(), List.of(frame(10L, 0), frame(20L, 0), frame(20L, 2)));
        MergedTrackData data = data(global, world);

        List<RawPacketFrame> frames = data.framesBetween(Duration.ZERO, Duration.ofNanos(100L))
                .toCompletableFuture().join();

        assertEquals(List.of(10L, 20L, 20L, 20L, 30L),
                frames.stream().map(RawPacketFrame::elapsedNanos).toList());
        assertEquals(List.of(0, 0, 1, 2, 0), frames.stream().map(RawPacketFrame::sequence).toList());
    }

    @Test
    void theLeastBufferedTrackDecidesTheProgress() {
        FakeTrack ahead = new FakeTrack(List.of(), List.of());
        ahead.progress = new PlaybackTimeline.BufferProgress(Duration.ofSeconds(4), Duration.ofSeconds(9), true);
        FakeTrack behind = new FakeTrack(List.of(), List.of());
        behind.progress = new PlaybackTimeline.BufferProgress(Duration.ofSeconds(1), Duration.ofSeconds(2), false);

        PlaybackTimeline.BufferProgress progress = data(ahead, behind).progress(Duration.ZERO);

        assertEquals(Duration.ofSeconds(1), progress.bufferedBehind());
        assertEquals(Duration.ofSeconds(2), progress.bufferedAhead());
        assertFalse(progress.minimumResumeSatisfied());
    }

    private static MergedTrackData data(FakeTrack... tracks) {
        return new MergedTrackData(List.of(tracks));
    }

    private static RawPacketFrame frame(long elapsedNanos, int sequence) {
        return new RawPacketFrame(elapsedNanos, elapsedNanos / 10L, sequence, 1, PacketPayload.copyOf(new byte[0]));
    }

    private static final class FakeTrack implements MergedTrackData.TrackData {
        private final List<RawPacketFrame> checkpoint;
        private final List<RawPacketFrame> frames;
        private PlaybackTimeline.BufferProgress progress =
                new PlaybackTimeline.BufferProgress(Duration.ZERO, Duration.ZERO, true);
        private List<RawPacketFrame> window = List.of();
        private BarrierTimeline.Barrier requestedCheckpoint;
        private BarrierTimeline.Barrier requestedAfter;

        private FakeTrack(List<RawPacketFrame> checkpoint, List<RawPacketFrame> frames) {
            this.checkpoint = checkpoint;
            this.frames = frames;
        }

        @Override
        public CompletionStage<PlaybackTimeline.BufferProgress> ensureAvailable(
                Duration position, PlaybackSpeed speed, PrefetchPlanner.Direction direction) {
            return CompletableFuture.completedFuture(progress);
        }

        @Override
        public CompletionStage<ReplayCheckpoint> checkpoint(BarrierTimeline.Barrier barrier) {
            requestedCheckpoint = barrier;
            return CompletableFuture.completedFuture(new ReplayCheckpoint(barrier.ordinal(), StatePart.single(checkpoint), window));
        }

        @Override
        public CompletionStage<List<RawPacketFrame>> framesBetween(
                Duration startInclusive, Duration endInclusive) {
            return CompletableFuture.completedFuture(frames);
        }

        @Override
        public CompletionStage<List<RawPacketFrame>> framesAfter(
                BarrierTimeline.Barrier barrier, Duration endExclusive) {
            requestedAfter = barrier;
            return CompletableFuture.completedFuture(frames);
        }

        @Override
        public PlaybackTimeline.BufferProgress progress(Duration position) {
            return progress;
        }

        @Override
        public void close() {
        }
    }
}
