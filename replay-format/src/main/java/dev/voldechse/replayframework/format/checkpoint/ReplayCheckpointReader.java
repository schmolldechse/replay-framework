package dev.voldechse.replayframework.format.checkpoint;

import dev.voldechse.replayframework.format.CorruptReplayArtifactException;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.ReplayFormatVersions;
import dev.voldechse.replayframework.format.internal.BinaryArtifact;
import dev.voldechse.replayframework.format.internal.FrameBody;
import dev.voldechse.replayframework.format.internal.Wire;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;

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
            int baseDistance = Wire.readVarInt(file, "checkpoint base");
            int partCount = Wire.readVarInt(file, "checkpoint part count");
            // Never reserve memory from an untrusted count.
            List<Long> keys = new ArrayList<>();
            List<Integer> sizes = new ArrayList<>();
            long key = 0L;
            long frameCount = 0L;
            for (int part = 0; part < partCount; part++) {
                key += Wire.unzigzag(Wire.readVarLong(file, "checkpoint part key"));
                keys.add(key);
                sizes.add(Wire.readVarInt(file, "checkpoint part frame count"));
                frameCount += sizes.getLast();
            }
            frameCount += Wire.readVarInt(file, "checkpoint window frame count");
            long uncompressedLength = Wire.readVarLong(file, "checkpoint uncompressed length");
            List<RawPacketFrame> frames = FrameBody.read(file, frameCount, uncompressedLength).frames();
            try {
                List<StatePart> state = new ArrayList<>(keys.size());
                int start = 0;
                for (int part = 0; part < keys.size(); part++) {
                    int end = start + sizes.get(part);
                    state.add(new StatePart(keys.get(part), frames.subList(start, end)));
                    start = end;
                }
                return new ReplayCheckpoint(
                        ordinal,
                        baseDistance == 0 ? OptionalInt.empty() : OptionalInt.of(ordinal - baseDistance),
                        state,
                        frames.subList(start, frames.size()));
            } catch (IllegalArgumentException exception) {
                throw new CorruptReplayArtifactException("decoded checkpoint values are invalid", exception);
            }
        }
    }
}
