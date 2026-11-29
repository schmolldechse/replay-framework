package dev.voldechse.replayframework.format.index;

import dev.voldechse.replayframework.format.ReplayFormatVersions;
import dev.voldechse.replayframework.format.internal.AtomicFiles;
import dev.voldechse.replayframework.format.internal.BinaryArtifact;
import dev.voldechse.replayframework.format.internal.Wire;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Writes the uncompressed seek index of a track.
 *
 * <p>Layout after the magic {@code RFI1} and the format version: point count
 * (VarInt), then per point elapsed time (VarLong), checkpoint ordinal
 * (VarInt), segment ordinal (VarInt) and frame offset (VarLong).</p>
 */
public final class ReplayIndexWriter {


    /** Creates a stateless index writer. */
    public ReplayIndexWriter() {
    }

    /**
     * Writes an index without replacing an existing target.
     *
     * @param target final index path
     * @param index immutable index to write
     * @throws IOException when the index cannot be written or published
     */
    public void write(Path target, ReplayIndex index) throws IOException {
        Objects.requireNonNull(index, "index");
        AtomicFiles.write(target, output -> {
            BinaryArtifact.writeStart(output, ReplayFormatVersions.Artifact.INDEX);
            Wire.writeVarInt(output, index.points().size());
            for (SeekPoint point : index.points()) {
                Wire.writeVarLong(output, point.elapsedNanos());
                Wire.writeVarInt(output, point.checkpointOrdinal());
                Wire.writeVarInt(output, point.segmentOrdinal());
                Wire.writeVarLong(output, point.frameOffset());
            }
        });
    }
}
