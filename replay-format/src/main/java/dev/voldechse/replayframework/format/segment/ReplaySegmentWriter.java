package dev.voldechse.replayframework.format.segment;

import dev.voldechse.replayframework.format.CompressionId;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.internal.BinaryArtifact;
import dev.voldechse.replayframework.format.internal.FrameBody;
import dev.voldechse.replayframework.format.internal.FrameCodec;
import dev.voldechse.replayframework.format.track.TrackDescriptor;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Single-owner writer for one immutable replay segment.
 *
 * <p>Frames are first written to an uncompressed temporary file because the
 * header counts are only known after the last frame. The segment becomes
 * visible at its target only when {@link #finish()} succeeds.</p>
 */
public final class ReplaySegmentWriter implements AutoCloseable {

    private enum State {
        /** Frames may be appended and the segment has not been published. */
        OPEN,
        /** The complete segment is visible at the final target path. */
        FINISHED,
        /** Writing stopped after an error or explicit cancellation. */
        ABORTED
    }

    private final String adapterId;
    private final FrameBody.Writer body;
    private State state = State.OPEN;
    private RawPacketFrame first;
    private RawPacketFrame last;

    /**
     * Creates a writer for a not-yet-existing target path.
     *
     * @param target final segment path
     * @param adapterId adapter that produced the frames
     * @param track the track the segment belongs to
     * @throws IOException if the temporary file cannot be created
     */
    public ReplaySegmentWriter(Path target, String adapterId, TrackDescriptor track)
            throws IOException {
        this.adapterId = BinaryArtifact.requireAdapterId(adapterId);
        this.body = new FrameBody.Writer(target, Objects.requireNonNull(track, "track"));
    }

    /**
     * Appends one frame in capture order.
     *
     * @param frame frame to append
     * @throws IOException when the temporary file cannot accept the frame
     * @throws IllegalArgumentException when ordering or size invariants fail
     * @throws IllegalStateException when the writer is not open
     */
    public void append(RawPacketFrame frame) throws IOException {
        ensureOpen();
        Objects.requireNonNull(frame, "frame");
        if (last != null && FrameCodec.precedes(frame, last)) {
            throw new IllegalArgumentException(
                    "frames must be ordered by elapsed time, server tick and sequence");
        }
        try {
            body.append(frame);
        } catch (IOException failure) {
            abortAfter(failure);
            throw failure;
        }
        if (first == null) {
            first = frame;
        }
        last = frame;
    }

    /** Returns the number of accepted frames. */
    public long frameCount() {
        return body.frameCount();
    }

    /** Returns the encoded length of the uncompressed frame body. */
    public long uncompressedLength() {
        return body.uncompressedLength();
    }

    /**
     * Compresses the frames and atomically moves the segment to its target.
     *
     * @return the written header
     * @throws IOException when compression, I/O or the final move fails
     */
    public SegmentHeader finish() throws IOException {
        ensureOpen();
        SegmentHeader header = new SegmentHeader(
                SegmentHeader.CURRENT_FORMAT_VERSION,
                adapterId,
                first == null ? 0L : first.elapsedNanos(),
                last == null ? 0L : last.elapsedNanos(),
                body.frameCount(),
                CompressionId.ZSTD,
                body.uncompressedLength());
        try {
            body.publish(header::write);
        } catch (IOException | RuntimeException failure) {
            state = State.ABORTED;
            throw failure;
        }
        state = State.FINISHED;
        return header;
    }

    /**
     * Aborts the writer and removes its temporary file.
     *
     * @throws IOException when the temporary file cannot be closed or removed
     */
    public void abort() throws IOException {
        if (state == State.FINISHED) {
            throw new IllegalStateException("finished writer cannot be aborted");
        }
        if (state == State.ABORTED) {
            return;
        }
        state = State.ABORTED;
        body.close();
    }

    /**
     * Closes an open writer through the abort path. Finished and aborted
     * writers are already closed.
     *
     * @throws IOException when cleanup fails
     */
    @Override
    public void close() throws IOException {
        if (state == State.OPEN) {
            abort();
        }
    }

    private void ensureOpen() {
        if (state != State.OPEN) {
            throw new IllegalStateException("segment writer is " + state);
        }
    }

    private void abortAfter(Exception failure) {
        state = State.ABORTED;
        try {
            body.close();
        } catch (IOException cleanup) {
            failure.addSuppressed(cleanup);
        }
    }
}
