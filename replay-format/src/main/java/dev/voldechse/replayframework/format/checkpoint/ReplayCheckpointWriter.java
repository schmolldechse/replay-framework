package dev.voldechse.replayframework.format.checkpoint;

import dev.voldechse.replayframework.format.CompressionId;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.ReplayFormatVersions;
import dev.voldechse.replayframework.format.internal.AtomicFiles;
import dev.voldechse.replayframework.format.internal.BinaryArtifact;
import dev.voldechse.replayframework.format.internal.FrameBody;
import dev.voldechse.replayframework.format.internal.Wire;
import dev.voldechse.replayframework.format.track.TrackDescriptor;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Writes one immutable, compressed checkpoint artifact.
 *
 * <p>Layout after the magic {@code RFC1} and the format version: adapter ID
 * (length-prefixed UTF-8), ordinal (VarInt), elapsed time (VarLong), frame
 * count (VarLong), compression (VarInt), uncompressed body length (VarLong),
 * then the compressed frame body.</p>
 */
public final class ReplayCheckpointWriter {

    private final Path target;
    private final String adapterId;
    private final TrackDescriptor track;
    private boolean written;

    /**
     * Creates a writer whose target must not already exist.
     *
     * @param target final checkpoint path
     * @param adapterId adapter identifier stored in the checkpoint header
     * @param track the track the checkpoint belongs to
     * @throws IOException if the target directory cannot be created
     */
    public ReplayCheckpointWriter(Path target, String adapterId, TrackDescriptor track)
            throws IOException {
        this.track = Objects.requireNonNull(track, "track");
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
        try (FrameBody.Writer body = new FrameBody.Writer(target, track)) {
            for (RawPacketFrame frame : checkpoint.initializationFrames()) {
                body.append(frame);
            }
            body.publish(output -> {
                BinaryArtifact.writeStart(output, ReplayFormatVersions.Artifact.CHECKPOINT);
                BinaryArtifact.writeAdapterId(output, adapterId);
                Wire.writeVarInt(output, checkpoint.ordinal());
                Wire.writeVarLong(output, checkpoint.elapsedNanos());
                Wire.writeVarLong(output, body.frameCount());
                Wire.writeVarInt(output, CompressionId.ZSTD.wireCode());
                Wire.writeVarLong(output, body.uncompressedLength());
            });
        }
    }
}
