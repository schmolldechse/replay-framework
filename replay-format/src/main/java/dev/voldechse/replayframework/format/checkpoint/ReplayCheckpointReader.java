package dev.voldechse.replayframework.format.checkpoint;

import dev.voldechse.replayframework.format.CorruptReplayArtifactException;
import dev.voldechse.replayframework.format.ReplayFormatVersions;
import dev.voldechse.replayframework.format.internal.BinaryArtifact;
import dev.voldechse.replayframework.format.internal.FrameBody;
import dev.voldechse.replayframework.format.internal.Wire;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/** Strict reader for checkpoints. */
public final class ReplayCheckpointReader {

    /** Creates a stateless checkpoint reader. */
    public ReplayCheckpointReader() {
    }

    /**
     * Reads and validates one complete checkpoint.
     *
     * @param source checkpoint path
     * @return decoded checkpoint
     * @throws IOException when the source cannot be opened
     * @throws CorruptReplayArtifactException when the source is invalid
     */
    public ReplayCheckpoint read(Path source)
            throws IOException, CorruptReplayArtifactException {
        Objects.requireNonNull(source, "source");
        try (InputStream file = new BufferedInputStream(Files.newInputStream(source))) {
            BinaryArtifact.readStart(file, ReplayFormatVersions.Artifact.CHECKPOINT);
            BinaryArtifact.readAdapterId(file);
            int ordinal = Wire.readVarInt(file, "checkpoint ordinal");
            long stateCount = Wire.readVarLong(file, "checkpoint state frame count");
            long frameCount = Wire.readVarLong(file, "checkpoint frame count");
            if (frameCount > Integer.MAX_VALUE || stateCount > frameCount) {
                throw new CorruptReplayArtifactException("checkpoint frame counts are invalid");
            }
            long uncompressedLength = Wire.readVarLong(file, "checkpoint uncompressed length");
            FrameBody.Decoded body = FrameBody.read(file, frameCount, uncompressedLength);
            try {
                return new ReplayCheckpoint(
                        ordinal,
                        body.frames().subList(0, (int) stateCount),
                        body.frames().subList((int) stateCount, body.frames().size()));
            } catch (IllegalArgumentException | NullPointerException exception) {
                throw new CorruptReplayArtifactException("decoded checkpoint values are invalid", exception);
            }
        }
    }
}
