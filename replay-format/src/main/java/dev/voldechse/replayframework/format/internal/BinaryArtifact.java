package dev.voldechse.replayframework.format.internal;

import dev.voldechse.replayframework.format.CorruptReplayArtifactException;
import dev.voldechse.replayframework.format.ReplayFormatVersions;
import dev.voldechse.replayframework.format.UnsupportedReplayFormatException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Objects;

/**
 * The start every binary artifact shares: four magic bytes that name the
 * artifact kind, then its format version as a VarInt.
 *
 * <p>The version is checked right after the magic, before any other field
 * is read, because a newer version may lay out the rest differently.</p>
 *
 * <p>Not API: the package is internal to the replay format.</p>
 */
public final class BinaryArtifact {

    /** Longest adapter ID in a header, in UTF-8 bytes. */
    public static final int MAX_ADAPTER_ID_BYTES = 255;

    private BinaryArtifact() {
    }

    /** Writes the magic and the current version of an artifact kind. */
    public static void writeStart(OutputStream output, ReplayFormatVersions.Artifact artifact)
            throws IOException {
        output.write(magic(artifact));
        Wire.writeVarInt(output, artifact.current());
    }

    /**
     * Reads the magic and the version of an artifact kind.
     *
     * @return the version the artifact declares; readable by this framework
     * @throws UnsupportedReplayFormatException when the version cannot be read
     * @throws CorruptReplayArtifactException when the magic does not match
     */
    public static int readStart(InputStream input, ReplayFormatVersions.Artifact artifact)
            throws IOException, CorruptReplayArtifactException {
        byte[] expected = magic(artifact);
        byte[] actual = Wire.readBytes(input, expected.length, artifact.name().toLowerCase() + " magic");
        if (!Arrays.equals(expected, actual)) {
            throw Wire.corrupt(artifact.name().toLowerCase() + " magic is not "
                    + new String(expected, StandardCharsets.US_ASCII));
        }
        int version = Wire.readVarInt(input, "format version");
        artifact.requireReadable(version);
        return version;
    }

    /**
     * Validates an adapter ID for a header.
     *
     * @return the ID
     * @throws IllegalArgumentException when it is empty or too long
     */
    public static String requireAdapterId(String adapterId) {
        Objects.requireNonNull(adapterId, "adapterId");
        int length = Wire.utf8(adapterId).length;
        if (length == 0 || length > MAX_ADAPTER_ID_BYTES) {
            throw new IllegalArgumentException(
                    "adapterId must have 1 to " + MAX_ADAPTER_ID_BYTES + " UTF-8 bytes");
        }
        return adapterId;
    }

    /** Writes an adapter ID. */
    public static void writeAdapterId(OutputStream output, String adapterId) throws IOException {
        Wire.writeString(output, requireAdapterId(adapterId));
    }

    /** Reads an adapter ID. */
    public static String readAdapterId(InputStream input)
            throws IOException, CorruptReplayArtifactException {
        return Wire.readString(input, MAX_ADAPTER_ID_BYTES, "adapter id");
    }

    private static byte[] magic(ReplayFormatVersions.Artifact artifact) {
        String magic = switch (Objects.requireNonNull(artifact, "artifact")) {
            case SEGMENT -> "RFS1";
            case INDEX -> "RFI1";
            case CHECKPOINT -> "RFC1";
            case MANIFEST -> throw new IllegalArgumentException("the manifest is JSON");
        };
        return magic.getBytes(StandardCharsets.US_ASCII);
    }
}
