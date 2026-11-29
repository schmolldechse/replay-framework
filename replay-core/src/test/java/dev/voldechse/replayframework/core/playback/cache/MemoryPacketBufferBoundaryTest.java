package dev.voldechse.replayframework.core.playback.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.voldechse.replayframework.format.PacketPhase;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.index.SeekPoint;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

class MemoryPacketBufferBoundaryTest {

    @Test
    void checkpointOffsetIsAnExclusiveBoundaryEvenAtTheSameTimestamp() {
        MemoryPacketBuffer buffer = new MemoryPacketBuffer(64L * 1024L);
        RawPacketFrame before = frame(100L, 10L, 0, 1);
        RawPacketFrame atBoundary = frame(100L, 10L, 1, 2);
        RawPacketFrame after = frame(101L, 10L, 2, 3);
        buffer.addSegment(
                2,
                List.of(before, atBoundary, after),
                List.of(0L, 12L, 24L));

        List<RawPacketFrame> result = buffer.framesAfter(
                new SeekPoint(100L, 1, 2, 12L),
                Duration.ofNanos(102L));

        assertEquals(List.of(atBoundary, after), result);
    }

    @Test
    void laterSegmentsRemainPartOfCheckpointReconstruction() {
        MemoryPacketBuffer buffer = new MemoryPacketBuffer(64L * 1024L);
        RawPacketFrame anchorTail = frame(100L, 10L, 1, 2);
        RawPacketFrame laterSegment = frame(101L, 11L, 0, 3);
        buffer.addSegment(2, List.of(anchorTail), List.of(12L));
        buffer.addSegment(3, List.of(laterSegment), List.of(0L));

        assertEquals(
                List.of(anchorTail, laterSegment),
                buffer.framesAfter(
                        new SeekPoint(100L, 1, 2, 12L),
                        Duration.ofNanos(102L)));
    }

    @Test
    void rangeQueriesFindTheBoundariesWithinAndAcrossSegments() {
        MemoryPacketBuffer buffer = new MemoryPacketBuffer(64L * 1024L);
        RawPacketFrame a = frame(100L, 10L, 0, 1);
        RawPacketFrame b = frame(200L, 11L, 0, 2);
        RawPacketFrame c = frame(200L, 11L, 1, 3);
        RawPacketFrame d = frame(300L, 12L, 0, 4);
        RawPacketFrame e = frame(300L, 13L, 0, 5);
        buffer.addSegment(1, List.of(d, e), List.of(0L, 12L));
        buffer.addSegment(0, List.of(a, b, c), List.of(0L, 12L, 24L));

        assertEquals(List.of(b, c), buffer.framesBetween(Duration.ofNanos(200L), Duration.ofNanos(300L)));
        assertEquals(List.of(a, b, c, d, e), buffer.framesBetween(Duration.ZERO, Duration.ofNanos(301L)));
        assertEquals(List.of(c, d, e).subList(1, 3),
                buffer.framesBetween(Duration.ofNanos(201L), Duration.ofNanos(400L)));
        assertEquals(List.of(), buffer.framesBetween(Duration.ofNanos(101L), Duration.ofNanos(200L)));
        assertEquals(5, buffer.frameCount());
        assertEquals(5L * (MemoryPacketBuffer.FRAME_OVERHEAD_BYTES + 1L), buffer.accountedBytes());
    }

    private static RawPacketFrame frame(
            long elapsedNanos,
            long serverTick,
            int sequence,
            int packetId) {
        return new RawPacketFrame(
                elapsedNanos,
                serverTick,
                sequence,
                PacketPhase.PLAY,
                packetId,
                new byte[] {(byte) packetId});
    }
}
