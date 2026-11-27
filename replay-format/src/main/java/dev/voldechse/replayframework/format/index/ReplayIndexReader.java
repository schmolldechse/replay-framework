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

/** Strict reader for the seek index of a track. */
public final class ReplayIndexReader {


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
                int entryCount = Wire.readVarInt(input, "index entry count");
                long remainingBytes = fileSize - input.count();
                long minimumEntryBytes;
                try {
                    minimumEntryBytes = Math.multiplyExact((long) entryCount, 4L);
                } catch (ArithmeticException exception) {
                    throw corrupt("index entry count is too large", exception);
                }
                if (minimumEntryBytes > remainingBytes) {
                    throw corrupt("index entry count exceeds the remaining file length");
                }

                List<SeekPoint> points = new ArrayList<>(entryCount);
                for (int index = 0; index < entryCount; index++) {
                    long elapsedNanos = Wire.readVarLong(
                            input, "index elapsed time");
                    int checkpointOrdinal = Wire.readVarInt(
                            input, "index checkpoint ordinal");
                    int segmentOrdinal = Wire.readVarInt(
                            input, "index segment ordinal");
                    long frameOffset = Wire.readVarLong(
                            input, "index frame offset");
                    try {
                        points.add(new SeekPoint(
                                elapsedNanos,
                                checkpointOrdinal,
                                segmentOrdinal,
                                frameOffset));
                    } catch (IllegalArgumentException exception) {
                        throw corrupt("decoded index point is invalid", exception);
                    }
                }
                if (input.read() != -1) {
                    throw corrupt("index contains bytes after its declared entries");
                }
                try {
                    return ReplayIndex.of(points);
                } catch (IllegalArgumentException | NullPointerException exception) {
                    throw corrupt("decoded index ordering is invalid", exception);
                }
            } catch (CorruptReplayArtifactException exception) {
                throw exception;
            } catch (IOException exception) {
                throw corrupt("could not decode the index artifact", exception);
            }
        }
    }

    private static CorruptReplayArtifactException corrupt(String message) {
        return new CorruptReplayArtifactException(message);
    }

    private static CorruptReplayArtifactException corrupt(String message, Throwable cause) {
        return new CorruptReplayArtifactException(message, cause);
    }
}
