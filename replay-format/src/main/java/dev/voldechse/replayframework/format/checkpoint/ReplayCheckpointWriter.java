package dev.voldechse.replayframework.format.checkpoint;

import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.ReplayFormatVersions;
import dev.voldechse.replayframework.format.internal.AtomicFiles;
import dev.voldechse.replayframework.format.internal.BinaryArtifact;
import dev.voldechse.replayframework.format.internal.FrameBody;
import dev.voldechse.replayframework.format.internal.Wire;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Writes one immutable, compressed checkpoint artifact.
 *
 * <p>Layout after the magic {@code RFC1} and the format version: adapter ID
 * (length-prefixed UTF-8), ordinal of the barrier (VarInt), number of state
 * frames (VarLong), number of all frames (VarLong), uncompressed body length
 * (VarLong), then the compressed frame body: the state, then the window. The
 * compression is fixed by the format version.</p>
 */
public final class ReplayCheckpointWriter {

    private final Path target;
    private final String adapterId;
    private boolean written;

    /**
     * Creates a writer whose target must not already exist.
     *
     * @param target final checkpoint path
     * @param adapterId adapter identifier stored in the checkpoint header
     * @throws IOException if the target directory cannot be created
     */
    public ReplayCheckpointWriter(Path target, String adapterId) throws IOException {
        this.adapterId = BinaryArtifact.requireAdapterId(adapterId);
        this.target = AtomicFiles.prepare(target);
    }

    /**
     * Writes and publishes the checkpoint exactly once.
     *
     * @param checkpoint checkpoint to encode
     * @throws IOException when encoding or publication fails
     */
    public void write(ReplayCheckpoint checkpoint) throws IOException {
        Objects.requireNonNull(checkpoint, "checkpoint");
        if (written) {
            throw new IllegalStateException("checkpoint writer was already used");
        }
        written = true;
        try (FrameBody.Writer body = new FrameBody.Writer(target)) {
            for (RawPacketFrame frame : checkpoint.frames()) {
                body.append(frame);
            }
            body.publish(output -> {
                BinaryArtifact.writeStart(output, ReplayFormatVersions.Artifact.CHECKPOINT);
                BinaryArtifact.writeAdapterId(output, adapterId);
                Wire.writeVarInt(output, checkpoint.ordinal());
                Wire.writeVarLong(output, checkpoint.state().size());
                Wire.writeVarLong(output, body.frameCount());
                Wire.writeVarLong(output, body.uncompressedLength());
            });
        }
    }
}
