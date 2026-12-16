package dev.voldechse.replayframework.format.internal;

import com.github.luben.zstd.ZstdInputStream;
import com.github.luben.zstd.ZstdOutputStream;
import dev.voldechse.replayframework.format.CorruptReplayArtifactException;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.track.TrackDescriptor;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * The compressed frame body of segments and checkpoints: a header written
 * by the artifact, then one Zstandard stream of {@link FrameCodec} records.
 * The compression is part of the artifact format: another one is a new format
 * version.
 *
 * <p>Not API: the package is internal to the replay format.</p>
 */
public final class FrameBody {

    private static final int LEVEL = 3;
    /** The window of a {@link #LEVEL} stream; a reader never allocates a larger one. */
    private static final int WINDOW_LOG = 21;

    private FrameBody() {
    }

    /**
     * Collects the frames of a body in a temporary file, because the header
     * counts them, and then publishes header and compressed body.
     */
    public static final class Writer implements AutoCloseable {
        private final Path target;
        private final Path frames;
        private final FrameCodec.Encoder encoder;
        private OutputStream output;
        private long frameCount;
        private long uncompressedLength;

        /**
         * Opens the body of a new artifact.
         *
         * @param target the final artifact path; must not exist
         * @param track the track of the frames
         */
        public Writer(Path target, TrackDescriptor track) throws IOException {
            this.encoder = new FrameCodec.Encoder(Objects.requireNonNull(track, "track"));
            this.target = AtomicFiles.prepare(target);
            this.frames = AtomicFiles.temporary(this.target, ".frames");
            try {
                this.output = new BufferedOutputStream(Files.newOutputStream(
                        frames, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING));
            } catch (IOException | RuntimeException failure) {
                AtomicFiles.deleteAfterFailure(failure, frames);
                throw failure;
            }
        }

        /**
         * Appends the next frame.
         *
         * @throws IllegalArgumentException when the frame does not fit the body
         */
        public void append(RawPacketFrame frame) throws IOException {
            if (output == null) {
                throw new IllegalStateException("frame body is closed");
            }
            long length;
            try {
                length = Math.addExact(uncompressedLength, encoder.encodedLength(frame));
                Math.addExact(frameCount, 1L);
            } catch (ArithmeticException exception) {
                throw new IllegalArgumentException("frame body length overflow", exception);
            }
            encoder.write(output, frame);
            frameCount++;
            uncompressedLength = length;
        }

        /** The number of appended frames. */
        public long frameCount() {
            return frameCount;
        }

        /** The length of the uncompressed records. */
        public long uncompressedLength() {
            return uncompressedLength;
        }

        /**
         * Writes header and compressed body and moves the artifact to its
         * target. The writer is closed afterwards, also on failure.
         *
         * @param header writes the artifact header; it may use the counts
         */
        public void publish(AtomicFiles.Content header) throws IOException {
            Objects.requireNonNull(header, "header");
            Path artifact = null;
            try {
                closeOutput();
                artifact = AtomicFiles.temporary(target, ".artifact");
                try (OutputStream file = new BufferedOutputStream(Files.newOutputStream(
                        artifact, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING))) {
                    header.writeTo(file);
                    try (ZstdOutputStream compressed = new ZstdOutputStream(file, LEVEL)) {
                        Files.copy(frames, compressed);
                    }
                }
                // The frames go first, so a failed cleanup never leaves them
                // next to a published artifact.
                Files.deleteIfExists(frames);
                AtomicFiles.publish(artifact, target);
                artifact = null;
            } catch (IOException | RuntimeException failure) {
                AtomicFiles.deleteAfterFailure(failure, artifact);
                AtomicFiles.deleteAfterFailure(failure, frames);
                throw failure;
            }
        }

        /** Discards the body without publishing anything. */
        @Override
        public void close() throws IOException {
            IOException failure = null;
            try {
                closeOutput();
            } catch (IOException exception) {
                failure = exception;
            }
            try {
                Files.deleteIfExists(frames);
            } catch (IOException exception) {
                if (failure == null) {
                    failure = exception;
                } else {
                    failure.addSuppressed(exception);
                }
            }
            if (failure != null) {
                throw failure;
            }
        }

        private void closeOutput() throws IOException {
            if (output != null) {
                OutputStream closing = output;
                output = null;
                closing.close();
            }
        }
    }

    /**
     * The decoded frames of a body.
     *
     * @param frames the frames in body order
     * @param offsets the offset of each frame record in the uncompressed body
     */
    public record Decoded(List<RawPacketFrame> frames, List<Long> offsets) {
        /** Copies the lists. */
        public Decoded {
            frames = List.copyOf(frames);
            offsets = List.copyOf(offsets);
        }
    }

    /**
     * Reads the compressed body that follows a header, up to the end of the
     * file, and checks it against the counts of the header.
     *
     * @param file the artifact, positioned after its header
     * @param track the track of the frames; supplies their world
     * @param frameCount the number of frames the header declares
     * @param uncompressedLength the uncompressed length the header declares
     */
    public static Decoded read(
            InputStream file,
            TrackDescriptor track,
            long frameCount,
            long uncompressedLength) throws IOException, CorruptReplayArtifactException {
        FrameCodec.Decoder decoder = new FrameCodec.Decoder(track);
        // Never reserve memory from the untrusted frame count.
        List<RawPacketFrame> frames = new ArrayList<>();
        List<Long> offsets = new ArrayList<>();
        try (ZstdInputStream compressed =
                new ZstdInputStream(file).setContinuous(false).setLongMax(WINDOW_LOG)) {
            Streams.Counting body = new Streams.Counting(compressed);
            RawPacketFrame previous = null;
            for (long index = 0; index < frameCount; index++) {
                long offset = body.count();
                RawPacketFrame frame = decoder.read(body);
                if (previous != null && FrameCodec.precedes(frame, previous)) {
                    throw Wire.corrupt("frames are not ordered by time, tick and sequence");
                }
                frames.add(frame);
                offsets.add(offset);
                previous = frame;
            }
            if (body.read() != -1) {
                throw Wire.corrupt("body contains bytes beyond its declared frame count");
            }
            if (body.count() != uncompressedLength) {
                throw Wire.corrupt("uncompressed body length does not match the header");
            }
            if (file.read() != -1) {
                throw Wire.corrupt("artifact contains bytes after the Zstandard stream");
            }
        } catch (CorruptReplayArtifactException exception) {
            throw exception;
        } catch (IOException exception) {
            throw Wire.corrupt("could not decode the Zstandard body", exception);
        }
        return new Decoded(frames, offsets);
    }
}
