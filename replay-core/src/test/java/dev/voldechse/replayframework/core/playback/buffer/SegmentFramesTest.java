package dev.voldechse.replayframework.core.playback.buffer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.RawPacketFrame;
import java.util.List;
import org.junit.jupiter.api.Test;

class SegmentFramesTest {

    @Test
    void aBarrierCutsTheSegmentAtItsPlaceEvenWithinOneMoment() {
        RawPacketFrame before = frame(100L, 10L, 0);
        RawPacketFrame at = frame(100L, 10L, 1);
        RawPacketFrame after = frame(101L, 10L, 2);
        SegmentFrames segment = SegmentFrames.of(List.of(before, at, after), List.of(0L, 12L, 24L));

        assertEquals(List.of(at, after), segment.after(12L, 102L));
        assertEquals(List.of(at), segment.after(12L, 101L));
        assertEquals(List.of(), segment.after(24L, 101L));
    }

    @Test
    void rangesIncludeTheirStartAndExcludeTheirEnd() {
        RawPacketFrame a = frame(100L, 10L, 0);
        RawPacketFrame b = frame(200L, 11L, 0);
        RawPacketFrame c = frame(200L, 11L, 1);
        SegmentFrames segment = SegmentFrames.of(List.of(a, b, c), List.of(0L, 12L, 24L));

        assertEquals(List.of(b, c), segment.between(200L, 300L));
        assertEquals(List.of(a), segment.between(0L, 200L));
        assertEquals(List.of(), segment.between(101L, 200L));
        assertEquals(3L * (SegmentFrames.FRAME_OVERHEAD_BYTES + 1L), segment.bytes());
    }

    @Test
    void refusesFramesOutOfOrderAndOffsetsThatDoNotFit() {
        assertThrows(IllegalArgumentException.class, () -> SegmentFrames.of(
                List.of(frame(200L, 1L, 0), frame(100L, 1L, 0)), List.of(0L, 12L)));
        assertThrows(IllegalArgumentException.class, () -> SegmentFrames.of(
                List.of(frame(100L, 1L, 0)), List.of()));
    }

    private static RawPacketFrame frame(long elapsedNanos, long serverTick, int sequence) {
        return new RawPacketFrame(elapsedNanos, serverTick, sequence, 1, PacketPayload.copyOf(new byte[1]));
    }
}
