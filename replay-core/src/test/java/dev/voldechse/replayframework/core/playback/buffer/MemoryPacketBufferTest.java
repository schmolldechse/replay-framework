package dev.voldechse.replayframework.core.playback.buffer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.core.reading.track.SegmentFrames;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.RawPacketFrame;
import java.util.List;
import java.util.Set;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;

class MemoryPacketBufferTest {

    private static final long FRAME = SegmentFrames.FRAME_OVERHEAD_BYTES + 1L;

    @Test
    void rangesAreReadAcrossSegmentsInOrder() {
        MemoryPacketBuffer buffer = buffer(100);
        buffer.add(1, segment(300L, 301L), Set.of());
        buffer.add(0, segment(100L, 200L), Set.of());

        assertEquals(List.of(100L, 200L, 300L), times(buffer.framesBetween(0L, 301L)));
        assertEquals(List.of(200L, 300L), times(buffer.framesBetween(200L, 301L)));
        assertEquals(4L, buffer.frameCount());
        assertEquals(4L * FRAME, buffer.accountedBytes());
    }

    @Test
    void theFarthestSegmentGivesWayAsAWhole() {
        MemoryPacketBuffer buffer = buffer(3);
        buffer.add(0, segment(0L, 1L), Set.of());
        buffer.retain(10L, Set.of(0), Set.of());

        assertTrue(buffer.add(1, segment(10L, 11L), Set.of()));

        assertFalse(buffer.holds(0));
        assertEquals(List.of(10L, 11L), times(buffer.framesBetween(0L, 12L)));
    }

    @Test
    void aPrefetchThatDoesNotFitGivesWayToThePinnedSegment() {
        MemoryPacketBuffer buffer = buffer(2);
        buffer.retain(100L, Set.of(), Set.of());
        assertTrue(buffer.add(0, segment(100L, 150L), Set.of(0)));

        assertFalse(buffer.add(1, segment(900L), Set.of(0)), "the farther, unpinned prefetch is dropped");

        assertEquals(Set.of(0), buffer.segments().keySet());
        assertEquals(2L * FRAME, buffer.accountedBytes());
    }

    @Test
    void pinnedSegmentsMayExceedTheBudgetRatherThanBreakPlayback() {
        MemoryPacketBuffer buffer = buffer(2);
        buffer.add(0, segment(100L, 150L), Set.of(0));

        assertTrue(buffer.add(1, segment(200L), Set.of(0, 1)));
        assertEquals(Set.of(0, 1), buffer.segments().keySet());
    }

    @Test
    void aSegmentLargerThanTheWholeBudgetIsRefused() {
        MemoryPacketBuffer buffer = buffer(1);

        assertThrows(MemoryPacketBuffer.MemoryBufferCapacityException.class,
                () -> buffer.add(0, segment(0L, 1L), Set.of(0)));
        assertTrue(buffer.segments().isEmpty());
        assertEquals(0L, buffer.accountedBytes());
    }

    @Test
    void buffersOfOneSessionShareTheirBudget() {
        MemoryBudget budget = new MemoryBudget(3L * FRAME);
        MemoryPacketBuffer quiet = new MemoryPacketBuffer(budget);
        MemoryPacketBuffer dense = new MemoryPacketBuffer(budget);
        quiet.add(0, segment(100L), Set.of());
        dense.add(0, segment(100L, 110L), Set.of());

        assertEquals(3L * FRAME, budget.usedBytes());
        dense.clear();
        assertEquals(FRAME, budget.usedBytes(), "clearing returns the bytes to the session");
    }

    private static MemoryPacketBuffer buffer(int frames) {
        return new MemoryPacketBuffer(new MemoryBudget(frames * FRAME));
    }

    private static SegmentFrames segment(long... times) {
        List<RawPacketFrame> frames = LongStream.of(times).mapToObj(time ->
                new RawPacketFrame(time, time, 0, 1, PacketPayload.copyOf(new byte[1]))).toList();
        return SegmentFrames.of(frames, LongStream.range(0, times.length).boxed().toList());
    }

    private static List<Long> times(List<RawPacketFrame> frames) {
        return frames.stream().map(RawPacketFrame::elapsedNanos).toList();
    }
}
