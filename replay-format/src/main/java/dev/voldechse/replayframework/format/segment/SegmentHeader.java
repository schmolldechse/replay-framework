package dev.voldechse.replayframework.format.segment;

import dev.voldechse.replayframework.format.CompressionId;
import dev.voldechse.replayframework.format.CorruptReplayArtifactException;
import dev.voldechse.replayframework.format.ReplayFormatVersions;
import dev.voldechse.replayframework.format.internal.BinaryArtifact;
import dev.voldechse.replayframework.format.internal.Wire;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Objects;

/**
 * Metadata stored before a compressed replay segment body.
 *
 * <p>Layout after the magic {@code RFS1} and the format version: adapter ID
 * (length-prefixed UTF-8), start and end time (VarLong), frame count
 * (VarLong), compression (VarInt), uncompressed body length (VarLong).</p>
 *
 * @param formatVersion binary segment format version
 * @param adapterId adapter identifier that produced the segment
 * @param startElapsedNanos elapsed time of the first frame
 * @param endElapsedNanos elapsed time of the last frame
 * @param frameCount number of frames in the segment
 * @param compressionId compression used for the frame body
 * @param uncompressedLength byte length of the uncompressed frame body
 */
public record SegmentHeader(
        int formatVersion,
        String adapterId,
        long startElapsedNanos,
        long endElapsedNanos,
        long frameCount,
        CompressionId compressionId,
        long uncompressedLength) {

    /** The segment format version this framework writes. */
    public static final int CURRENT_FORMAT_VERSION = ReplayFormatVersions.Artifact.SEGMENT.current();

    /** Validates the header values. */
    public SegmentHeader {
        if (!ReplayFormatVersions.Artifact.SEGMENT.readable(formatVersion)) {
            throw new IllegalArgumentException("unsupported segment format version: " + formatVersion);
        }
        BinaryArtifact.requireAdapterId(adapterId);
        if (startElapsedNanos < 0 || endElapsedNanos < 0) {
            throw new IllegalArgumentException("segment times must not be negative");
        }
        if (endElapsedNanos < startElapsedNanos) {
            throw new IllegalArgumentException("endElapsedNanos must not precede startElapsedNanos");
        }
        if (frameCount < 0) {
            throw new IllegalArgumentException("frameCount must not be negative");
        }
        Objects.requireNonNull(compressionId, "compressionId");
        if (uncompressedLength < 0) {
            throw new IllegalArgumentException("uncompressedLength must not be negative");
        }
    }

    void write(OutputStream output) throws IOException {
        BinaryArtifact.writeStart(output, ReplayFormatVersions.Artifact.SEGMENT);
        BinaryArtifact.writeAdapterId(output, adapterId);
        Wire.writeVarLong(output, startElapsedNanos);
        Wire.writeVarLong(output, endElapsedNanos);
        Wire.writeVarLong(output, frameCount);
        Wire.writeVarInt(output, compressionId.wireCode());
        Wire.writeVarLong(output, uncompressedLength);
    }

    static SegmentHeader read(InputStream input) throws IOException, CorruptReplayArtifactException {
        int formatVersion = BinaryArtifact.readStart(input, ReplayFormatVersions.Artifact.SEGMENT);
        String adapterId = BinaryArtifact.readAdapterId(input);
        long start = Wire.readVarLong(input, "segment start time");
        long end = Wire.readVarLong(input, "segment end time");
        long frameCount = Wire.readVarLong(input, "frame count");
        if (frameCount > Integer.MAX_VALUE) {
            throw new CorruptReplayArtifactException("frame count cannot be represented by a frame list");
        }
        int compression = Wire.readVarInt(input, "compression id");
        long uncompressedLength = Wire.readVarLong(input, "uncompressed length");
        try {
            return new SegmentHeader(
                    formatVersion, adapterId, start, end, frameCount,
                    CompressionId.fromWireCode(compression), uncompressedLength);
        } catch (IllegalArgumentException exception) {
            throw new CorruptReplayArtifactException("segment header values are invalid", exception);
        }
    }
}
