package dev.voldechse.replayframework.format.checkpoint;

import dev.voldechse.replayframework.format.CorruptReplayArtifactException;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.RawPacketFrame;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReplayCheckpointCodecTest {

    @TempDir
    Path temporaryDirectory;

    /** The state and what was captured while it was read stay apart, because several tracks are restored together. */
    @Test
    void keepsTheStateAndTheWindowApart() throws Exception {
        Path target = temporaryDirectory.resolve("00000000.checkpoint");
        ReplayCheckpoint checkpoint = new ReplayCheckpoint(
                4,
                List.of(RawPacketFrame.untimed(3, PacketPayload.copyOf(new byte[]{0x01, 0x02, 0x03})),
                        RawPacketFrame.untimed(3, PacketPayload.copyOf(new byte[]{0x04}))),
                List.of(new RawPacketFrame(0L, 40L, 5, 7, PacketPayload.copyOf(new byte[]{0x7F, (byte) 0xFF})),
                        new RawPacketFrame(20_000L, 41L, 0, 7, PacketPayload.copyOf(new byte[0]))));

        new ReplayCheckpointWriter(target, "paper-26.2").write(checkpoint);

        ReplayCheckpoint decoded = new ReplayCheckpointReader().read(target);
        assertEquals(checkpoint, decoded);
        assertEquals(List.of(3, 3, 7, 7), decoded.frames().stream().map(RawPacketFrame::packetId).toList());
    }

    @Test
    void theWindowIsInCaptureOrder() {
        RawPacketFrame earlier = new RawPacketFrame(10L, 1L, 0, 1, PacketPayload.copyOf(new byte[0]));
        RawPacketFrame later = new RawPacketFrame(10L, 1L, 1, 1, PacketPayload.copyOf(new byte[0]));

        assertThrows(IllegalArgumentException.class,
                () -> new ReplayCheckpoint(0, List.of(), List.of(later, earlier)));
        assertTrue(ReplayCheckpoint.empty(0).isEmpty());
    }

    @Test
    void aLaterCheckpointVersionIsUnsupported() throws Exception {
        Path target = temporaryDirectory.resolve("later.checkpoint");
        Files.write(target, new byte[] {
                'R', 'F', 'C', '1', (byte) (dev.voldechse.replayframework.format.ReplayFormatVersions.Artifact.CHECKPOINT.current() + 1)});

        assertThrows(
                dev.voldechse.replayframework.format.UnsupportedReplayFormatException.class,
                () -> new ReplayCheckpointReader().read(target));
    }

    @Test
    void truncatedCheckpointFailsAsCorruptArtifact() throws Exception {
        Path target = temporaryDirectory.resolve("00000001.checkpoint");
        ReplayCheckpoint checkpoint = new ReplayCheckpoint(1, List.of(new RawPacketFrame(100L, 1L, 0, 1, PacketPayload.copyOf(new byte[]{0x01, 0x02}))), List.of());
        new ReplayCheckpointWriter(target, "paper-26.2").write(checkpoint);

        byte[] complete = Files.readAllBytes(target);
        Path truncated = temporaryDirectory.resolve("00000001-truncated.checkpoint");
        Files.write(truncated, complete, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
        try (var channel = Files.newByteChannel(truncated, StandardOpenOption.WRITE)) {
            channel.truncate(Math.max(1L, complete.length - 5L));
        }

        assertThrows(
                CorruptReplayArtifactException.class,
                () -> new ReplayCheckpointReader().read(truncated));
    }

    @Test
    void trailingBytesAfterCheckpointStreamFailAsCorruptArtifact() throws Exception {
        Path target = temporaryDirectory.resolve("00000002.checkpoint");
        ReplayCheckpoint checkpoint = new ReplayCheckpoint(2, List.of(new RawPacketFrame(100L, 1L, 0, 1, PacketPayload.copyOf(new byte[]{0x01}))), List.of());
        new ReplayCheckpointWriter(target, "paper-26.2").write(checkpoint);
        Files.write(target, new byte[]{0x42}, StandardOpenOption.APPEND);

        assertThrows(
                CorruptReplayArtifactException.class,
                () -> new ReplayCheckpointReader().read(target));
    }
}
