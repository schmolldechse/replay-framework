package dev.voldechse.replayframework.format.checkpoint;

import dev.voldechse.replayframework.format.CorruptReplayArtifactException;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.checkpoint.StatePart;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.OptionalInt;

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
        ReplayCheckpoint checkpoint = new ReplayCheckpoint(4, StatePart.single(List.of(RawPacketFrame.untimed(3, PacketPayload.copyOf(new byte[]{0x01, 0x02, 0x03})),
                        RawPacketFrame.untimed(3, PacketPayload.copyOf(new byte[]{0x04})))), List.of(new RawPacketFrame(0L, 40L, 5, 7, PacketPayload.copyOf(new byte[]{0x7F, (byte) 0xFF})),
                        new RawPacketFrame(20_000L, 41L, 0, 7, PacketPayload.copyOf(new byte[0]))));

        new ReplayCheckpointWriter(target, "paper-26.2").write(checkpoint);

        ReplayCheckpoint decoded = new ReplayCheckpointReader().read(target);
        assertEquals(checkpoint, decoded);
        assertEquals(List.of(3, 3, 7, 7), decoded.frames().stream().map(RawPacketFrame::packetId).toList());
    }

    @Test
    void namesThePartsOfItsBaseAndHoldsTheOthers() throws Exception {
        ReplayCheckpoint base = new ReplayCheckpoint(
                3, List.of(part(-5L, 1), part(7L, 2), part(-StatePart.KEY_LIMIT + 1, 3)), List.of());
        ReplayCheckpoint later = new ReplayCheckpoint(
                9, OptionalInt.of(3),
                List.of(new StatePart(-StatePart.KEY_LIMIT + 1, List.of()), part(7L, 4), part(StatePart.KEY_LIMIT - 1, 5)),
                List.of(new RawPacketFrame(5L, 40L, 5, 6, PacketPayload.copyOf(new byte[0]))));
        Path target = temporaryDirectory.resolve("later.checkpoint");

        new ReplayCheckpointWriter(target, "paper-26.2").write(later);

        ReplayCheckpoint decoded = new ReplayCheckpointReader().read(target);
        assertEquals(later, decoded);
        assertEquals(List.of(3, 4, 5, 6),
                decoded.on(base).frames().stream().map(RawPacketFrame::packetId).toList());
    }

    @Test
    void aBaseIsAnEarlierCompleteCheckpointWithTheNamedParts() {
        ReplayCheckpoint base = new ReplayCheckpoint(0, List.of(part(1L, 1)), List.of());
        List<StatePart> named = List.of(new StatePart(1L, List.of()));
        ReplayCheckpoint second = new ReplayCheckpoint(1, OptionalInt.of(0), named, List.of());
        ReplayCheckpoint third = new ReplayCheckpoint(2, OptionalInt.of(1), named, List.of());
        ReplayCheckpoint unknown = new ReplayCheckpoint(
                1, OptionalInt.of(0), List.of(new StatePart(2L, List.of())), List.of());

        assertThrows(IllegalArgumentException.class, () -> new StatePart(StatePart.KEY_LIMIT, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new ReplayCheckpoint(0, named, List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> new ReplayCheckpoint(1, OptionalInt.of(1), named, List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> new ReplayCheckpoint(0, List.of(part(1L, 1), part(1L, 2)), List.of()));
        assertThrows(IllegalArgumentException.class, () -> third.on(second), "a base has no base");
        assertThrows(IllegalArgumentException.class, () -> third.on(base), "another checkpoint");
        assertThrows(IllegalArgumentException.class, () -> unknown.on(base), "the part is missing");
        assertEquals(base.state(), second.on(base).state());
    }

    private static StatePart part(long key, int packetId) {
        return new StatePart(key, List.of(RawPacketFrame.untimed(packetId, PacketPayload.copyOf(new byte[] {1}))));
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
        ReplayCheckpoint checkpoint = new ReplayCheckpoint(1, StatePart.single(List.of(new RawPacketFrame(100L, 1L, 0, 1, PacketPayload.copyOf(new byte[]{0x01, 0x02})))), List.of());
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
        ReplayCheckpoint checkpoint = new ReplayCheckpoint(2, StatePart.single(List.of(new RawPacketFrame(100L, 1L, 0, 1, PacketPayload.copyOf(new byte[]{0x01})))), List.of());
        new ReplayCheckpointWriter(target, "paper-26.2").write(checkpoint);
        Files.write(target, new byte[]{0x42}, StandardOpenOption.APPEND);

        assertThrows(
                CorruptReplayArtifactException.class,
                () -> new ReplayCheckpointReader().read(target));
    }
}
