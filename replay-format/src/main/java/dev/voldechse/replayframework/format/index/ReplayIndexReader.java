package dev.voldechse.replayframework.format.index;

import dev.voldechse.replayframework.format.CorruptReplayArtifactException;
import dev.voldechse.replayframework.format.ReplayFormatVersions;
import dev.voldechse.replayframework.format.internal.BinaryArtifact;
import dev.voldechse.replayframework.format.internal.Streams;
import dev.voldechse.replayframework.format.internal.Wire;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Strict reader for the index of a track. */
public final class ReplayIndexReader {

    /** The least bytes a seek point takes on the wire. */
    private static final long MINIMUM_POINT_BYTES = 4L;
    /** The least bytes a segment window takes on the wire. */
    private static final long MINIMUM_WINDOW_BYTES = 3L;

    /** Creates a stateless index reader. */
    public ReplayIndexReader() {
    }

    /**
     * Reads and validates one complete index.
     *
     * @param source index path
     * @return decoded immutable index
     * @throws IOException when the source cannot be opened
     * @throws CorruptReplayArtifactException when the source is invalid
     */
    public ReplayIndex read(Path source)
            throws IOException, CorruptReplayArtifactException {
        Objects.requireNonNull(source, "source");
        long fileSize = Files.size(source);
        try (InputStream file = new BufferedInputStream(Files.newInputStream(source))) {
            Streams.Counting input = new Streams.Counting(file);
            try {
                BinaryArtifact.readStart(input, ReplayFormatVersions.Artifact.INDEX);
                int pointCount = readCount(input, fileSize, "seek point", MINIMUM_POINT_BYTES);
                List<SeekPoint> points = new ArrayList<>(pointCount);
                long elapsed = 0L;
                for (int ordinal = 0; ordinal < pointCount; ordinal++) {
                    elapsed = Math.addExact(elapsed, Wire.readVarLong(input, "seek point time"));
                    int segmentOrdinal = Wire.readVarInt(input, "seek point segment ordinal");
                    long frameOffset = Wire.readVarLong(input, "seek point frame offset");
                    int stored = Wire.readVarInt(input, "seek point checkpoint flag");
                    if (stored != 0 && stored != 1) {
                        throw corrupt("seek point checkpoint flag is not 0 or 1");
                    }
                    points.add(new SeekPoint(elapsed, ordinal, segmentOrdinal, frameOffset, stored == 1));
                }

                int windowCount = readCount(input, fileSize, "segment", MINIMUM_WINDOW_BYTES);
                List<SegmentWindow> windows = new ArrayList<>(windowCount);
                long end = 0L;
                for (int ordinal = 0; ordinal < windowCount; ordinal++) {
                    long start = Math.addExact(end, Wire.readVarLong(input, "segment start time"));
                    end = Math.addExact(start, Wire.readVarLong(input, "segment duration"));
                    long frameCount = Wire.readVarLong(input, "segment frame count");
                    windows.add(new SegmentWindow(start, end, frameCount));
                }
                if (input.read() != -1) {
                    throw corrupt("index contains bytes after its declared entries");
                }
                return ReplayIndex.of(points, windows);
            } catch (CorruptReplayArtifactException exception) {
                throw exception;
            } catch (IllegalArgumentException | ArithmeticException exception) {
                throw corrupt("decoded index is invalid", exception);
            } catch (IOException exception) {
                throw corrupt("could not decode the index artifact", exception);
            }
        }
    }

    private static int readCount(Streams.Counting input, long fileSize, String name, long minimumBytes)
            throws IOException {
        int count = Wire.readVarInt(input, "index " + name + " count");
        long remainingBytes = fileSize - input.count();
        long needed;
        try {
            needed = Math.multiplyExact((long) count, minimumBytes);
        } catch (ArithmeticException exception) {
            throw corrupt("index " + name + " count is too large", exception);
        }
        if (needed > remainingBytes) {
            throw corrupt("index " + name + " count exceeds the remaining file length");
        }
        return count;
    }

    private static CorruptReplayArtifactException corrupt(String message) {
        return new CorruptReplayArtifactException(message);
    }

    private static CorruptReplayArtifactException corrupt(String message, Throwable cause) {
        return new CorruptReplayArtifactException(message, cause);
    }
}
