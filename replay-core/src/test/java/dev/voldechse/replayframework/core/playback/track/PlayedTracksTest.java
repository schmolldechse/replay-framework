package dev.voldechse.replayframework.core.playback.track;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.core.async.TestOwner;
import dev.voldechse.replayframework.core.playback.buffer.BufferWindow;
import dev.voldechse.replayframework.core.playback.buffer.MemoryBudget;
import dev.voldechse.replayframework.core.playback.buffer.PlaybackBuffer;
import dev.voldechse.replayframework.core.playback.metrics.PlaybackObserver;
import dev.voldechse.replayframework.core.playback.timeline.PlaybackData;
import dev.voldechse.replayframework.core.playback.timeline.TestTimelines;
import dev.voldechse.replayframework.core.reading.track.TestTrack;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpoint;
import dev.voldechse.replayframework.format.checkpoint.StatePart;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import dev.voldechse.replayframework.format.track.TrackId;
import dev.voldechse.replayframework.format.track.type.GlobalTrack;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.Test;

class PlayedTracksTest {

    private static final BarrierTimeline BARRIERS = BarrierTimeline.ofTimes(List.of(0L, 5L));

    private final TestOwner owner = new TestOwner();

    /**
     * A player's spawn needs the profile the global track holds. When the
     * player joined while the checkpoint was read, both are in the windows,
     * and when only the spawn is, the profile is in the state.
     */
    @Test
    void restoresTheStateOfEveryTrackBeforeAnythingCapturedMeanwhile() throws Exception {
        Fixed global = new Fixed(List.of(packet(1), packet(2)), List.of(frame(20L, 7)), List.of(frame(40L, 1)));
        Fixed world = new Fixed(List.of(packet(3)), List.of(frame(10L, 6), frame(20L, 8)), List.of(frame(30L, 1)));
        BarrierTimeline.Barrier barrier = new BarrierTimeline.Barrier(1, 5L);

        PlaybackData.Excerpt excerpt = played(global, world).restore(barrier, 100L).call();

        assertEquals(List.of(packet(1), packet(2), packet(3), frame(10L, 6), frame(20L, 7), frame(20L, 8)),
                excerpt.checkpoint());
        assertEquals(List.of(frame(30L, 1), frame(40L, 1)), excerpt.frames());
        assertEquals(List.of(barrier, barrier), List.of(global.asked, world.asked), "all tracks share the barrier");
        excerpt.keep().run();
        assertTrue(global.kept && world.kept);
    }

    @Test
    void mergesFramesOfAllTracksInCaptureOrder() {
        Fixed global = new Fixed(List.of(), List.of(), List.of(frame(20L, 1), frame(30L, 0)));
        Fixed world = new Fixed(List.of(), List.of(), List.of(frame(10L, 0), frame(20L, 0), frame(20L, 2)));

        List<RawPacketFrame> frames = played(global, world).framesBetween(0L, 100L);

        assertEquals(List.of(10L, 20L, 20L, 20L, 30L), frames.stream().map(RawPacketFrame::elapsedNanos).toList());
        assertEquals(List.of(0, 0, 1, 2, 0), frames.stream().map(RawPacketFrame::sequence).toList());
    }

    @Test
    void theLeastCoveredTrackDecides() {
        Fixed far = new Fixed(List.of(), List.of(), List.of());
        far.window = new BufferWindow(2L, 90L);
        Fixed near = new Fixed(List.of(), List.of(), List.of());
        near.window = new BufferWindow(0L, 20L);
        near.complete = false;

        PlayedTracks played = played(near, far);

        assertEquals(new BufferWindow(2L, 20L), played.window(10L));
        assertFalse(played.holds(0L, 10L));
        assertEquals(1, far.asks, "every track is asked, so all that is missing is loaded at once");
    }

    @Test
    void aTrackThatIsReadThroughItsBufferPlaysLikeAnyOther() throws Exception {
        TestTrack reader = TestTrack.of(new GlobalTrack(new TrackId(0)), BARRIERS,
                Map.of(1, List.of(packet(9))), List.of(frame(1L, 1), frame(6L, 1), frame(8L, 1)));
        PlayedTracks played = new PlayedTracks();
        BufferedTrack track = new BufferedTrack(reader, 10L, TestTimelines.OPTIONS,
                new PlaybackBuffer.Shared(PlaybackObserver.NONE, new MemoryBudget(10_000L)), owner);
        played.play(List.of(track));

        PlaybackData.Excerpt excerpt = played.restore(BARRIERS.barriers().get(1), 8L).call();
        assertEquals(List.of(packet(9)), excerpt.checkpoint());
        assertEquals(List.of(frame(6L, 1)), excerpt.frames());
        assertFalse(played.window(6L).ahead(6L) > 0L);

        excerpt.keep().run();
        assertTrue(played.holds(0L, 10L));
        assertEquals(List.of(frame(8L, 1)), played.framesBetween(7L, 10L));
        assertEquals(List.of(frame(8L, 1)), played.read(7L, 10L).call().frames());
        assertEquals(1, reader.segmentReads.get(), "what is in memory is not read again");
    }

    private static PlayedTracks played(PlayedTracks.Track... tracks) {
        PlayedTracks played = new PlayedTracks();
        played.play(List.of(tracks));
        return played;
    }

    private static RawPacketFrame packet(int packetId) {
        return RawPacketFrame.untimed(packetId, PacketPayload.copyOf(new byte[0]));
    }

    private static RawPacketFrame frame(long elapsedNanos, int sequence) {
        return new RawPacketFrame(elapsedNanos, elapsedNanos / 10L, sequence, 1, PacketPayload.copyOf(new byte[0]));
    }

    /** A track that always holds the same. */
    private static final class Fixed implements PlayedTracks.Track {
        private final List<RawPacketFrame> state;
        private final List<RawPacketFrame> meanwhile;
        private final List<RawPacketFrame> frames;
        private BufferWindow window = new BufferWindow(0L, 100L);
        private boolean complete = true;
        private BarrierTimeline.Barrier asked;
        private boolean kept;
        private int asks;

        private Fixed(List<RawPacketFrame> state, List<RawPacketFrame> meanwhile, List<RawPacketFrame> frames) {
            this.state = state;
            this.meanwhile = meanwhile;
            this.frames = frames;
        }

        @Override
        public void move(long positionNanos, PlaybackSpeed speed) {
        }

        @Override
        public boolean holds(long startNanos, long endNanos) {
            asks++;
            return complete;
        }

        @Override
        public List<RawPacketFrame> framesBetween(long startNanos, long endNanos) {
            return frames;
        }

        @Override
        public BufferWindow window(long positionNanos) {
            return window;
        }

        @Override
        public Callable<PlayedTracks.Restored> restore(BarrierTimeline.Barrier barrier, long endNanos) {
            asked = barrier;
            return () -> new PlayedTracks.Restored(
                    new ReplayCheckpoint(barrier.ordinal(), StatePart.single(state), meanwhile), frames, () -> kept = true);
        }

        @Override
        public Callable<PlaybackData.Excerpt> read(long startNanos, long endNanos) {
            return () -> new PlaybackData.Excerpt(List.of(), frames, () -> kept = true);
        }

        @Override
        public void close() {
        }
    }
}
