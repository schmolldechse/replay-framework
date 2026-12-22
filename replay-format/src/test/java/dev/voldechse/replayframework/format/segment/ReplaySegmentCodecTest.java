package dev.voldechse.replayframework.format.segment;

import dev.voldechse.replayframework.format.CorruptReplayArtifactException;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.ReplayFormatVersions;
import dev.voldechse.replayframework.format.UnsupportedReplayFormatException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReplaySegmentCodecTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void roundTripPreservesHeaderFramesAndPayloadCopies() throws Exception {
        Path target = temporaryDirectory.resolve("00000000.segment");
        byte[] configurationPayload = {0x01, 0x02, 0x03};
        byte[] emptyPayload = {};
        byte[] playPayload = {0x7F, 0x00, (byte) 0xFF};

        SegmentHeader writtenHeader;
        try (ReplaySegmentWriter writer = new ReplaySegmentWriter(target, "paper-26.2")) {
            writer.append(new RawPacketFrame(100L, 40L, 0, 3, PacketPayload.copyOf(configurationPayload)));
            configurationPayload[0] = 0x55;
            writer.append(new RawPacketFrame(200L, 40L, 1, 7, PacketPayload.copyOf(emptyPayload)));
            writer.append(new RawPacketFrame(300L, 41L, 0, 11, PacketPayload.copyOf(playPayload)));
            writtenHeader = writer.finish();
        }

        ReplaySegmentReader.DecodedSegment decoded =
                new ReplaySegmentReader().read(target);

        assertNotNull(decoded);
        assertEquals(SegmentHeader.CURRENT_FORMAT_VERSION, writtenHeader.formatVersion());
        assertEquals("paper-26.2", writtenHeader.adapterId());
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
                3, new byte[]{0x01, 0x02, 0x03});
        assertFrame(decoded.frames().get(1), 200L, 40L, 1,
                7, new byte[0]);
        assertFrame(decoded.frames().get(2), 300L, 41L, 0,
                11, new byte[]{0x7F, 0x00, (byte) 0xFF});
    }

    @Test
    void truncatedSegmentFailsAsCorruptArtifact() throws Exception {
        Path target = temporaryDirectory.resolve("00000001.segment");
        try (ReplaySegmentWriter writer = new ReplaySegmentWriter(target, "paper-26.2")) {
            writer.append(new RawPacketFrame(1L, 1L, 0, 1, PacketPayload.copyOf(new byte[]{0x01})));
            writer.append(new RawPacketFrame(2L, 1L, 1, 2, PacketPayload.copyOf(new byte[]{0x02, 0x03})));
            writer.finish();
        }

        byte[] complete = Files.readAllBytes(target);
        Path truncated = temporaryDirectory.resolve("00000001-truncated.segment");
        Files.write(truncated, Arrays.copyOf(complete, complete.length - 5));

        assertThrows(
                CorruptReplayArtifactException.class,
                () -> new ReplaySegmentReader().read(truncated));
    }

    @Test
    void aLaterSegmentVersionIsUnsupported() throws Exception {
        Path target = temporaryDirectory.resolve("later.segment");
        int later = ReplayFormatVersions.Artifact.SEGMENT.current() + 1;
        Files.write(target, new byte[] {'R', 'F', 'S', '1', (byte) later});

        UnsupportedReplayFormatException failure = assertThrows(
                UnsupportedReplayFormatException.class,
                () -> new ReplaySegmentReader().read(target));
        assertEquals(later, failure.version());
    }

    @Test
    void aBodyLargerThanTheWindowRoundTrips() throws Exception {
        Path target = temporaryDirectory.resolve("large.segment");
        byte[] payload = new byte[5 << 20];
        new Random(1).nextBytes(payload);
        try (ReplaySegmentWriter writer = new ReplaySegmentWriter(target, "paper-26.2")) {
            writer.append(new RawPacketFrame(1L, 1L, 0, 1, PacketPayload.copyOf(payload)));
            writer.finish();
        }

        assertArrayEquals(payload, new ReplaySegmentReader().read(target).frames().getFirst().payload().toByteArray());
    }

    @Test
    void aLargerWindowThanTheWriterUsesIsRejected() throws Exception {
        Path target = temporaryDirectory.resolve("window.segment");
        ByteArrayOutputStream segment = new ByteArrayOutputStream();
        // header: the current version, adapter "a", no frames
        segment.write(new byte[] {
                'R', 'F', 'S', '1', (byte) ReplayFormatVersions.Artifact.SEGMENT.current(), 1, 'a', 0, 0, 0, 0});
        // an empty Zstandard frame that declares a window of 4 MiB (2^22)
        segment.write(new byte[] {0x28, (byte) 0xB5, 0x2F, (byte) 0xFD, 0, (byte) ((22 - 10) << 3), 1, 0, 0});
        Files.write(target, segment.toByteArray());

        CorruptReplayArtifactException failure = assertThrows(
                CorruptReplayArtifactException.class,
                () -> new ReplaySegmentReader().read(target));
        assertTrue(failure.getCause().getMessage().contains("too much memory"), failure.getCause().getMessage());
    }

    private static void assertFrame(
            RawPacketFrame actual,
            long elapsedNanos,
            long serverTick,
            int sequence,
            int packetId,
            byte[] payload) {
        assertEquals(elapsedNanos, actual.elapsedNanos());
        assertEquals(serverTick, actual.serverTick());
        assertEquals(sequence, actual.sequence());
        assertEquals(packetId, actual.packetId());
        assertArrayEquals(payload, actual.payload().toByteArray());
    }

    @Test
    void storesTimeAndTickAsChangesSoAFrameHeaderStaysSmall() throws Exception {
        Path target = temporaryDirectory.resolve("small.segment");
        long firstTime = 3_600_000_000_000L;
        SegmentHeader header;
        try (ReplaySegmentWriter writer = new ReplaySegmentWriter(target, "paper-26.2")) {
            writer.append(frame(firstTime, 72_000L, 0));
            long afterFirst = writer.uncompressedLength();
            writer.append(frame(firstTime + 1_000L, 72_000L, 1));
            long secondRecord = writer.uncompressedLength() - afterFirst;
            // length, time change, tick change, sequence, packet ID, payload length: one byte
            // each except the two-byte time change, followed by three payload bytes.
            assertEquals(10L, secondRecord);
            header = writer.finish();
        }
        assertEquals(2L, header.frameCount());
    }

    @Test
    void decodesATickThatMovesBackAtALaterTime() throws Exception {
        List<RawPacketFrame> written = List.of(frame(100L, 20L, 0), frame(200L, 19L, 0));
        Path target = temporaryDirectory.resolve("tick.segment");
        try (ReplaySegmentWriter writer = new ReplaySegmentWriter(target, "paper-26.2")) {
            for (RawPacketFrame frame : written) {
                writer.append(frame);
            }
            writer.finish();
        }

        assertEquals(written, new ReplaySegmentReader().read(target).frames());
    }

    private static RawPacketFrame frame(long elapsedNanos, long serverTick, int sequence) {
        return new RawPacketFrame(
                elapsedNanos, serverTick, sequence, 45, PacketPayload.copyOf(new byte[] {1, 2, 3}));
    }
}
