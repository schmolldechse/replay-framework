package dev.voldechse.replayframework.format.index;

import dev.voldechse.replayframework.format.ReplayFormatVersions;
import dev.voldechse.replayframework.format.internal.AtomicFiles;
import dev.voldechse.replayframework.format.internal.BinaryArtifact;
import dev.voldechse.replayframework.format.internal.Wire;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Writes the index of a track.
 *
 * <p>Layout after the magic {@code RFI1} and the format version: seek point
 * count (VarInt), then per seek point the time since the previous one
 * (VarLong), segment ordinal (VarInt), frame offset (VarLong) and whether a
 * checkpoint is stored (VarInt, 0 or 1); then segment count (VarInt) and per
 * segment the time since the end of the previous one (VarLong), its duration
 * (VarLong) and frame count (VarLong). A seek point's checkpoint ordinal is
 * its position.</p>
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
            long previous = 0L;
            for (SeekPoint point : index.points()) {
                Wire.writeVarLong(output, point.elapsedNanos() - previous);
                previous = point.elapsedNanos();
                Wire.writeVarInt(output, point.segmentOrdinal());
                Wire.writeVarLong(output, point.frameOffset());
                Wire.writeVarInt(output, point.checkpointStored() ? 1 : 0);
            }
            Wire.writeVarInt(output, index.segments().size());
            previous = 0L;
            for (SegmentWindow window : index.segments()) {
                Wire.writeVarLong(output, window.startNanos() - previous);
                Wire.writeVarLong(output, window.endNanos() - window.startNanos());
                Wire.writeVarLong(output, window.frameCount());
                previous = window.endNanos();
            }
        });
    }
}
