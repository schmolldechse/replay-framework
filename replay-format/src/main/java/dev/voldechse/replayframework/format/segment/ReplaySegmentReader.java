package dev.voldechse.replayframework.format.segment;

import dev.voldechse.replayframework.format.CorruptReplayArtifactException;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.internal.FrameBody;
import dev.voldechse.replayframework.format.internal.FrameCodec;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/** Strict reader for replay segments. */
public final class ReplaySegmentReader {

    /** Creates a stateless segment reader. */
    public ReplaySegmentReader() {
    }

    /**
     * Reads and fully validates one segment.
     *
     * @param source segment path
     * @return complete decoded segment
     * @throws IOException when the source cannot be opened or read
     * @throws CorruptReplayArtifactException when the source is not a valid segment
     */
    public DecodedSegment read(Path source)
            throws IOException, CorruptReplayArtifactException {
        Objects.requireNonNull(source, "source");
        try (InputStream file = new BufferedInputStream(Files.newInputStream(source))) {
            SegmentHeader header = SegmentHeader.read(file);
            FrameBody.Decoded body = FrameBody.read(file, header.frameCount(), header.uncompressedLength());
            List<RawPacketFrame> frames = body.frames();
            if (!FrameCodec.ordered(frames)) {
                throw new CorruptReplayArtifactException("frames are not ordered by time, tick and sequence");
            }
            long start = frames.isEmpty() ? 0L : frames.getFirst().elapsedNanos();
            long end = frames.isEmpty() ? 0L : frames.getLast().elapsedNanos();
            if (header.startElapsedNanos() != start || header.endElapsedNanos() != end) {
                throw new CorruptReplayArtifactException("segment time bounds do not match its frames");
            }
            return new DecodedSegment(header, frames, body.offsets());
        }
    }

    /**
     * A decoded segment.
     *
     * @param header the segment header
     * @param frames the frames in order
     * @param frameOffsets the offset of each frame record in the uncompressed body
     */
    public record DecodedSegment(
            SegmentHeader header,
            List<RawPacketFrame> frames,
            List<Long> frameOffsets) {

        /** Validates that the offsets fit the frames and the body. */
        public DecodedSegment {
            Objects.requireNonNull(header, "header");
            frames = List.copyOf(frames);
            frameOffsets = List.copyOf(frameOffsets);
            if (frames.size() != frameOffsets.size()) {
                throw new IllegalArgumentException("frameOffsets must contain one entry per frame");
            }
            long previous = -1L;
            for (long offset : frameOffsets) {
                if (offset <= previous || offset >= header.uncompressedLength()) {
                    throw new IllegalArgumentException(
                            "frame offsets must be ordered within the segment body");
                }
                previous = offset;
            }
        }
    }
}
