package dev.voldechse.replayframework.format.checkpoint;

import dev.voldechse.replayframework.format.CompressionId;
import dev.voldechse.replayframework.format.CorruptReplayArtifactException;
import dev.voldechse.replayframework.format.ReplayFormatVersions;
import dev.voldechse.replayframework.format.internal.BinaryArtifact;
import dev.voldechse.replayframework.format.internal.FrameBody;
import dev.voldechse.replayframework.format.internal.Wire;
import dev.voldechse.replayframework.format.track.TrackDescriptor;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/** Strict reader for the checkpoints of one track. */
public final class ReplayCheckpointReader {

    /** Creates a stateless checkpoint reader. */
    public ReplayCheckpointReader() {
    }

    /**
     * Reads and validates one complete checkpoint.
     *
     * @param source checkpoint path
     * @param track the track the checkpoint belongs to; supplies the world of its frames
     * @return decoded checkpoint
     * @throws IOException when the source cannot be opened
     * @throws CorruptReplayArtifactException when the source is invalid
     */
    public ReplayCheckpoint read(Path source, TrackDescriptor track)
            throws IOException, CorruptReplayArtifactException {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(track, "track");
        try (InputStream file = new BufferedInputStream(Files.newInputStream(source))) {
            BinaryArtifact.readStart(file, ReplayFormatVersions.Artifact.CHECKPOINT);
            BinaryArtifact.readAdapterId(file);
            int ordinal = Wire.readVarInt(file, "checkpoint ordinal");
            long elapsedNanos = Wire.readVarLong(file, "checkpoint elapsed time");
            long frameCount = Wire.readVarLong(file, "checkpoint frame count");
            if (frameCount > Integer.MAX_VALUE) {
                throw new CorruptReplayArtifactException("checkpoint frame count cannot be represented");
            }
            int compression = Wire.readVarInt(file, "checkpoint compression id");
            long uncompressedLength = Wire.readVarLong(file, "checkpoint uncompressed length");
            CompressionId compressionId;
            try {
                compressionId = CompressionId.fromWireCode(compression);
            } catch (IllegalArgumentException exception) {
                throw new CorruptReplayArtifactException(
                        "unknown checkpoint compression id: " + compression, exception);
            }
            FrameBody.Decoded body = FrameBody.read(
                    file, track, compressionId, frameCount, uncompressedLength);
            try {
                return new ReplayCheckpoint(ordinal, elapsedNanos, body.frames());
            } catch (IllegalArgumentException | NullPointerException exception) {
                throw new CorruptReplayArtifactException("decoded checkpoint values are invalid", exception);
            }
        }
    }
}
