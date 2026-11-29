package dev.voldechse.replayframework.format.segment;

import dev.voldechse.replayframework.format.CompressionId;
import dev.voldechse.replayframework.format.CorruptReplayArtifactException;
import dev.voldechse.replayframework.format.PacketPhase;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.track.TrackDescriptor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReplaySegmentCodecTest {

    private static final TrackDescriptor TRACK = TrackDescriptor.global(0);

    @TempDir
    Path temporaryDirectory;

    @Test
    void roundTripPreservesHeaderFramesAndPayloadCopies() throws Exception {
        Path target = temporaryDirectory.resolve("00000000.segment");
        byte[] configurationPayload = {0x01, 0x02, 0x03};
        byte[] emptyPayload = {};
        byte[] playPayload = {0x7F, 0x00, (byte) 0xFF};

        SegmentHeader writtenHeader;
        try (ReplaySegmentWriter writer = new ReplaySegmentWriter(target, "paper-26.2", TRACK)) {
            writer.append(new RawPacketFrame(
                    100L, 40L, 0, PacketPhase.PLAY, 3, configurationPayload));
            configurationPayload[0] = 0x55;
            writer.append(new RawPacketFrame(
                    200L, 40L, 1, PacketPhase.PLAY, 7, emptyPayload));
            writer.append(new RawPacketFrame(
                    300L, 41L, 0, PacketPhase.PLAY, 11, playPayload));
            writtenHeader = writer.finish();
        }

        ReplaySegmentReader.DecodedSegment decoded =
                new ReplaySegmentReader().read(target, TRACK);

        assertNotNull(decoded);
        assertEquals(SegmentHeader.CURRENT_FORMAT_VERSION, writtenHeader.formatVersion());
        assertEquals("paper-26.2", writtenHeader.adapterId());
        assertEquals(CompressionId.ZSTD, writtenHeader.compressionId());
        assertEquals(100L, writtenHeader.startElapsedNanos());
        assertEquals(300L, writtenHeader.endElapsedNanos());
        assertEquals(3L, writtenHeader.frameCount());
        assertTrue(writtenHeader.uncompressedLength() > 0L);
        assertEquals(writtenHeader, decoded.header());
        assertEquals(3, decoded.frames().size());
        assertEquals(3, decoded.frameOffsets().size());
        assertEquals(0L, decoded.frameOffsets().getFirst());
        assertTrue(decoded.frameOffsets().get(0) < decoded.frameOffsets().get(1));
        assertTrue(decoded.frameOffsets().get(1) < decoded.frameOffsets().get(2));
        assertTrue(decoded.frameOffsets().getLast() < writtenHeader.uncompressedLength());

        assertFrame(decoded.frames().get(0), 100L, 40L, 0,
                PacketPhase.PLAY, 3, new byte[]{0x01, 0x02, 0x03});
        assertFrame(decoded.frames().get(1), 200L, 40L, 1,
                PacketPhase.PLAY, 7, new byte[0]);
        assertFrame(decoded.frames().get(2), 300L, 41L, 0,
                PacketPhase.PLAY, 11, new byte[]{0x7F, 0x00, (byte) 0xFF});
    }

    @Test
    void truncatedSegmentFailsAsCorruptArtifact() throws Exception {
        Path target = temporaryDirectory.resolve("00000001.segment");
        try (ReplaySegmentWriter writer = new ReplaySegmentWriter(target, "paper-26.2", TRACK)) {
            writer.append(new RawPacketFrame(
                    1L, 1L, 0, PacketPhase.PLAY, 1, new byte[]{0x01}));
            writer.append(new RawPacketFrame(
                    2L, 1L, 1, PacketPhase.PLAY, 2, new byte[]{0x02, 0x03}));
            writer.finish();
        }

        byte[] complete = Files.readAllBytes(target);
        Path truncated = temporaryDirectory.resolve("00000001-truncated.segment");
        Files.write(truncated, Arrays.copyOf(complete, complete.length - 5));

        assertThrows(
                CorruptReplayArtifactException.class,
                () -> new ReplaySegmentReader().read(truncated, TRACK));
    }

    private static void assertFrame(
            RawPacketFrame actual,
            long elapsedNanos,
            long serverTick,
            int sequence,
            PacketPhase phase,
            int packetId,
            byte[] payload) {
        assertEquals(elapsedNanos, actual.elapsedNanos());
        assertEquals(serverTick, actual.serverTick());
        assertEquals(sequence, actual.sequence());
        assertEquals(phase, actual.phase());
        assertEquals(packetId, actual.packetId());
        assertArrayEquals(payload, actual.payload());
    }
}
