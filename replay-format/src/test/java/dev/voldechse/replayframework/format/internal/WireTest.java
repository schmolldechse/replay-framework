package dev.voldechse.replayframework.format.internal;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.voldechse.replayframework.format.CorruptReplayArtifactException;
import dev.voldechse.replayframework.format.ReplayFormatVersions;
import dev.voldechse.replayframework.format.UnsupportedReplayFormatException;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class WireTest {

    @Test
    void varIntsAndVarLongsRoundTripInTheirShortestForm() throws Exception {
        for (long value : new long[] {0, 1, 127, 128, 16_383, 16_384, Integer.MAX_VALUE, Long.MAX_VALUE}) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            Wire.writeVarLong(output, value);
            assertEquals(Wire.sizeOfVarLong(value), output.size());
            assertEquals(value, Wire.readVarLong(input(output.toByteArray()), "value"));
        }
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        Wire.writeVarInt(output, 300);
        assertArrayEquals(new byte[] {(byte) 0xAC, 0x02}, output.toByteArray());
        assertEquals(300, Wire.readVarInt(input(output.toByteArray()), "value"));
    }

    @Test
    void rejectsTruncatedOverlongAndNonCanonicalNumbers() {
        assertCorrupt("truncated value", () -> Wire.readVarInt(input(new byte[] {(byte) 0x80}), "value"));
        assertCorrupt("non-canonical encoding of value",
                () -> Wire.readVarInt(input(new byte[] {(byte) 0x81, 0x00}), "value"));
        assertCorrupt("overflow in value", () -> Wire.readVarInt(
                input(new byte[] {(byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, 0x0F}), "value"));
        assertCorrupt("overlong encoding of value", () -> Wire.readVarInt(
                input(new byte[] {(byte) 0x80, (byte) 0x80, (byte) 0x80, (byte) 0x80, (byte) 0x80, 0}), "value"));
        assertThrows(IllegalArgumentException.class, () -> Wire.writeVarInt(new ByteArrayOutputStream(), -1));
    }

    @Test
    void stringsAreLengthPrefixedStrictUtf8WithinTheirLimit() throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        Wire.writeString(output, "paper-26.2");
        assertEquals("paper-26.2", Wire.readString(input(output.toByteArray()), 255, "adapter id"));

        assertCorrupt("adapter id length is outside 1 to 4 bytes",
                () -> Wire.readString(input(output.toByteArray()), 4, "adapter id"));
        assertCorrupt("adapter id is not valid UTF-8",
                () -> Wire.readString(input(new byte[] {2, (byte) 0xC3, 0x28}), 255, "adapter id"));
        assertThrows(IllegalArgumentException.class, () -> Wire.utf8("\uD800"));
    }

    @Test
    void binaryArtifactsStartWithMagicAndAReadableVersion() throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        BinaryArtifact.writeStart(output, ReplayFormatVersions.Artifact.INDEX);
        assertEquals(ReplayFormatVersions.Artifact.INDEX.current(),
                BinaryArtifact.readStart(input(output.toByteArray()), ReplayFormatVersions.Artifact.INDEX));

        assertCorrupt("segment magic is not RFS1", () -> BinaryArtifact.readStart(
                input(output.toByteArray()), ReplayFormatVersions.Artifact.SEGMENT));
        byte[] newer = "RFI1".getBytes(StandardCharsets.US_ASCII);
        byte[] bytes = new byte[] {newer[0], newer[1], newer[2], newer[3], 99};
        UnsupportedReplayFormatException unsupported = assertThrows(UnsupportedReplayFormatException.class,
                () -> BinaryArtifact.readStart(input(bytes), ReplayFormatVersions.Artifact.INDEX));
        assertEquals(99, unsupported.version());
    }

    private static ByteArrayInputStream input(byte[] bytes) {
        return new ByteArrayInputStream(bytes);
    }

    private static void assertCorrupt(String message, Reading reading) {
        CorruptReplayArtifactException exception =
                assertThrows(CorruptReplayArtifactException.class, reading::read);
        assertEquals(message, exception.getMessage());
    }

    @FunctionalInterface
    private interface Reading {
        void read() throws IOException;
    }
}
