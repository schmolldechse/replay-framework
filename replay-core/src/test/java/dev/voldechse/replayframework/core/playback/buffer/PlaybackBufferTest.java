package dev.voldechse.replayframework.core.playback.buffer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.api.playback.PlaybackBufferOptions;
import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.core.async.TestOwner;
import dev.voldechse.replayframework.core.playback.cache.MemoryBudget;
import dev.voldechse.replayframework.core.playback.cache.SegmentCache.SegmentRef;
import dev.voldechse.replayframework.core.playback.cache.SegmentFrames;
import dev.voldechse.replayframework.core.playback.metrics.PlaybackObserver;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.RawPacketFrame;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletionException;
import org.junit.jupiter.api.Test;

class PlaybackBufferTest {

    private static final long SECOND = TestSegments.SECOND;
    /** Segments at 0, 2, 4, 6 and 8 s, one second long each. */
    private static final List<SegmentRef> SEGMENTS = TestSegments.everyOtherSecond(5);
    private static final long DURATION = 10L * SECOND;
    private static final long FRAME = SegmentFrames.FRAME_OVERHEAD_BYTES + 1L;

    private final TestOwner owner = new TestOwner();
    private final List<String> reports = new ArrayList<>();
    private final List<Integer> reads = new ArrayList<>();
    private final Map<Integer, IOException> broken = new HashMap<>();
    private PlaybackObserver.ResidencySource residency;

    @Test
    void movingLoadsTheWindowAndDropsWhatLiesBehindIt() {
        PlaybackBuffer buffer = buffer(100);

        buffer.move(0L, PlaybackSpeed.NORMAL);
        assertEquals(List.of(0, 1), reads);
        assertTrue(buffer.holds(0L, 4L * SECOND));
        assertEquals(List.of(0L, SECOND, 2L * SECOND, 3L * SECOND), times(buffer.framesBetween(0L, 4L * SECOND)));
        assertEquals(new PlaybackObserver.Residency(2, 4L, 4L * FRAME, 100L * FRAME), residency.residency());

        buffer.move(5L * SECOND, PlaybackSpeed.NORMAL);
        assertEquals(List.of(0, 1, 2, 3, 4), reads);
        assertFalse(buffer.holds(0L, SECOND), "it is loaded again, but is not there yet or was dropped");
        assertTrue(reports.contains("evict 0"));
    }

    @Test
    void quietTimeBelongsToTheSegmentBeforeIt() {
        PlaybackBuffer buffer = buffer(100);
        buffer.move(0L, PlaybackSpeed.NORMAL);

        BufferWindow window = buffer.window(1_500_000_000L);

        assertEquals(1_500_000_000L, window.behind(1_500_000_000L));
        assertEquals(2_500_000_000L, window.ahead(1_500_000_000L), "up to the segment that is not loaded");
        assertEquals(0L, buffer.window(5L * SECOND).ahead(5L * SECOND));
        buffer.move(DURATION, PlaybackSpeed.NORMAL);
        assertEquals(SECOND, buffer.window(9L * SECOND).ahead(9L * SECOND), "the last one reaches to the end");
    }

    @Test
    void aTrackWithoutSegmentsLacksNothing() {
        PlaybackBuffer buffer = buffer(List.of(), 100);
        buffer.move(SECOND, PlaybackSpeed.NORMAL);

        assertTrue(buffer.holds(0L, DURATION + 1L));
        assertEquals(new BufferWindow(0L, DURATION), buffer.window(3L * SECOND));
    }

    @Test
    void whatIsMissingIsLoadedBeforeAnythingElse() {
        PlaybackBuffer buffer = new PlaybackBuffer(0, SEGMENTS, this::read, DURATION, options()
                .maxParallelFetches(1).preloadAhead(Duration.ofSeconds(20L)).build(), shared(100), owner);
        owner.hold();
        buffer.move(0L, PlaybackSpeed.NORMAL);

        assertFalse(buffer.holds(8L * SECOND, 9L * SECOND));
        assertFalse(buffer.holds(8L * SECOND, 9L * SECOND));
        owner.releaseAll();

        assertEquals(List.of(0, 4, 1, 2, 3), reads);
        assertTrue(buffer.holds(8L * SECOND, 9L * SECOND));
    }

    /** #16: a prefetch must not push out what is played, and is loaded again when it is needed. */
    @Test
    void aPrefetchWithoutRoomWaitsUntilItIsNeeded() {
        PlaybackBuffer buffer = buffer(3);

        buffer.move(500_000_000L, PlaybackSpeed.NORMAL);
        assertEquals(List.of("load 0", "load 1"), reports);
        assertEquals(1, residency.residency().segments(), "there is room for one, and that is the one played");
        buffer.move(SECOND - 1L, PlaybackSpeed.NORMAL);
        assertEquals(List.of(0, 1), reads, "it is not loaded again and again");
        assertTrue(buffer.holds(0L, SECOND + 1L));

        assertFalse(buffer.holds(SECOND, 2L * SECOND + 1L), "being loaded");
        buffer.move(2L * SECOND, PlaybackSpeed.NORMAL);
        assertTrue(buffer.holds(2L * SECOND, 3L * SECOND + 1L));
    }

    @Test
    void whatCannotBeReadIsAFailureOnlyOnceItIsNeeded() {
        IOException gone = new IOException("gone");
        broken.put(1, gone);
        PlaybackBuffer buffer = buffer(100);

        buffer.move(0L, PlaybackSpeed.NORMAL);
        assertTrue(buffer.holds(0L, SECOND + 1L));
        assertEquals(2L * SECOND, buffer.window(0L).ahead(0L));
        CompletionException failure = assertThrows(CompletionException.class, () -> buffer.holds(0L, 3L * SECOND));
        assertSame(gone, failure.getCause());

        broken.clear();
        buffer.move(1L, PlaybackSpeed.NORMAL);
        assertTrue(buffer.holds(0L, 3L * SECOND), "it is tried again as the playback comes closer");
    }

    @Test
    void whatArrivesAfterTheEndIsIgnored() {
        PlaybackBuffer buffer = buffer(100);
        owner.hold();
        buffer.move(0L, PlaybackSpeed.NORMAL);

        buffer.close();
        owner.releaseAll();

        assertEquals(PlaybackObserver.Residency.EMPTY, residency.residency());
        assertEquals(List.of(), reports);
    }

    private PlaybackBuffer buffer(int frames) {
        return buffer(SEGMENTS, frames);
    }

    private PlaybackBuffer buffer(List<SegmentRef> segments, int frames) {
        return new PlaybackBuffer(0, segments, this::read, DURATION, options().build(), shared(frames), owner);
    }

    private static PlaybackBufferOptions.Builder options() {
        return PlaybackBufferOptions.builder()
                .preloadAhead(Duration.ofSeconds(3L))
                .retainBehind(Duration.ofSeconds(1L))
                .minimumResumeBuffer(Duration.ofMillis(500L));
    }

    private PlaybackBuffer.Shared shared(int frames) {
        return new PlaybackBuffer.Shared(new PlaybackObserver() {
            @Override
            public void segmentLoaded(SegmentLoad load) {
                reports.add("load " + load.ordinal());
            }

            @Override
            public void segmentEvicted(int track, int ordinal) {
                reports.add("evict " + ordinal);
            }

            @Override
            public void bufferOpened(ResidencySource source) {
                residency = source;
            }
        }, new MemoryBudget(frames * FRAME));
    }

    /** Every segment has a frame at its start and one at its end. */
    private SegmentSource.LoadedSegment read(SegmentRef segment) throws IOException {
        reads.add(segment.ordinal());
        IOException failure = broken.get(segment.ordinal());
        if (failure != null) {
            throw failure;
        }
        return new SegmentSource.LoadedSegment(segment, SegmentFrames.of(
                List.of(frame(segment.startNanos()), frame(segment.endNanos())), List.of(0L, 1L)), true, 1L, 1L);
    }

    private static RawPacketFrame frame(long elapsedNanos) {
        return new RawPacketFrame(elapsedNanos, elapsedNanos, 0, 1, PacketPayload.copyOf(new byte[1]));
    }

    private static List<Long> times(List<RawPacketFrame> frames) {
        return frames.stream().map(RawPacketFrame::elapsedNanos).toList();
    }
}
