package dev.voldechse.replayframework.format.index;

import dev.voldechse.replayframework.format.CorruptReplayArtifactException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReplayIndexTest {

    private static final List<SegmentWindow> NO_SEGMENTS = List.of();

    @TempDir
    Path temporaryDirectory;

    @Test
    void seekFloorHandlesBeforeExactBetweenEqualTimeAndAfterTargets() {
        SeekPoint first = new SeekPoint(10L, 0, 0, 0L, true);
        SeekPoint second = new SeekPoint(20L, 1, 1, 24L, true);
        SeekPoint sameTime = new SeekPoint(20L, 2, 1, 24L, false);
        SeekPoint last = new SeekPoint(30L, 3, 2, 48L, true);
        ReplayIndex index = ReplayIndex.of(
                List.of(first, second, sameTime, last),
                List.of(window(10, 12), window(12, 20), window(20, 40)));

        assertTrue(index.seekFloor(Duration.ofNanos(9L)).isEmpty());
        assertEquals(first, index.seekFloor(Duration.ofNanos(10L)).orElseThrow());
        assertEquals(first, index.seekFloor(Duration.ofNanos(15L)).orElseThrow());
        assertEquals(sameTime, index.seekFloor(Duration.ofNanos(20L)).orElseThrow());
        assertEquals(last, index.seekFloor(Duration.ofNanos(100L)).orElseThrow());
    }

    @Test
    void indexRejectsNegativeTargetsAndMutableOrInconsistentContent() {
        SeekPoint first = new SeekPoint(10L, 0, 0, 0L, true);
        ReplayIndex index = ReplayIndex.of(List.of(first), List.of(window(10, 20)));

        assertThrows(IllegalArgumentException.class, () -> index.seekFloor(Duration.ofNanos(-1L)));
        assertThrows(UnsupportedOperationException.class,
                () -> index.points().add(new SeekPoint(20L, 1, 0, 24L, true)));
        assertThrows(UnsupportedOperationException.class,
                () -> index.segments().add(window(20, 30)));

        assertThrows(IllegalArgumentException.class,
                () -> ReplayIndex.of(List.of(), NO_SEGMENTS), "no initial point");
        assertThrows(IllegalArgumentException.class,
                () -> ReplayIndex.of(List.of(first, new SeekPoint(9L, 1, 0, 0L, true)), List.of(window(10, 20))),
                "time goes backwards");
        assertThrows(IllegalArgumentException.class,
                () -> ReplayIndex.of(List.of(first, new SeekPoint(20L, 2, 0, 0L, true)), List.of(window(10, 20))),
                "ordinal skipped");
        assertThrows(IllegalArgumentException.class,
                () -> ReplayIndex.of(List.of(
                        new SeekPoint(10L, 0, 0, 8L, true), new SeekPoint(20L, 1, 0, 4L, true)), List.of(window(10, 20))),
                "position goes backwards within a segment");
        assertThrows(IllegalArgumentException.class,
                () -> ReplayIndex.of(List.of(new SeekPoint(10L, 0, 1, 0L, true)), List.of(window(10, 20))),
                "segment does not exist");
        assertThrows(IllegalArgumentException.class,
                () -> ReplayIndex.of(List.of(new SeekPoint(10L, 0, 0, 5L, true)), NO_SEGMENTS),
                "a track without segments has no frame position");
        assertThrows(IllegalArgumentException.class,
                () -> ReplayIndex.of(List.of(first), List.of(window(10, 20), window(15, 30))),
                "overlapping segment windows");
    }

    @Test
    void binaryRoundTripPreservesPointsAndSegmentWindows() throws Exception {
        ReplayIndex expected = ReplayIndex.of(
                List.of(
                        new SeekPoint(0L, 0, 0, 0L, true),
                        new SeekPoint(20L, 1, 0, 24L, false),
                        new SeekPoint(30L, 2, 1, 0L, true)),
                List.of(window(1, 25), window(25, 40)));
        Path target = temporaryDirectory.resolve("index.bin");

        new ReplayIndexWriter().write(target, expected);

        ReplayIndex actual = new ReplayIndexReader().read(target);
        assertEquals(expected.points(), actual.points());
        assertEquals(expected.segments(), actual.segments());
        assertFalse(actual.points().get(1).checkpointStored());
    }

    @Test
    void indexSizeFollowsBarriersAndSegmentsNotFrames() throws Exception {
        int barriers = 240;
        List<SeekPoint> points = new java.util.ArrayList<>();
        for (int ordinal = 0; ordinal < barriers; ordinal++) {
            points.add(new SeekPoint(ordinal * 30_000_000_000L, ordinal, ordinal / 8, (ordinal % 8) * 4_000_000L, ordinal % 3 == 0));
        }
        List<SegmentWindow> windows = new java.util.ArrayList<>();
        for (int segment = 0; segment < barriers / 8; segment++) {
            windows.add(new SegmentWindow(segment * 240_000_000_000L + 1, (segment + 1) * 240_000_000_000L, 700_000L));
        }
        Path target = temporaryDirectory.resolve("index.bin");

        new ReplayIndexWriter().write(target, ReplayIndex.of(points, windows));

        assertTrue(Files.size(target) < 4_000, "two hours of barriers fit into a few kilobytes");
    }

    @Test
    void truncatedAndTrailingIndexBytesFailAsCorruptArtifact() throws Exception {
        ReplayIndex expected = ReplayIndex.of(
                List.of(new SeekPoint(10L, 0, 0, 0L, true)), List.of(window(10, 20)));
        Path target = temporaryDirectory.resolve("index.bin");
        new ReplayIndexWriter().write(target, expected);
        byte[] complete = Files.readAllBytes(target);

        Path truncated = temporaryDirectory.resolve("index-truncated.bin");
        Files.write(truncated, java.util.Arrays.copyOf(complete, complete.length - 1));
        assertThrows(CorruptReplayArtifactException.class, () -> new ReplayIndexReader().read(truncated));

        Path trailing = temporaryDirectory.resolve("index-trailing.bin");
        Files.write(trailing, complete);
        Files.write(trailing, new byte[]{0x42}, java.nio.file.StandardOpenOption.APPEND);
        assertThrows(CorruptReplayArtifactException.class, () -> new ReplayIndexReader().read(trailing));
    }

    @Test
    void invalidDecodedContentFailsAsCorruptArtifact() throws Exception {
        // One point whose checkpoint flag is 2.
        Path flag = temporaryDirectory.resolve("index-flag.bin");
        Files.write(flag, new byte[]{'R', 'F', 'I', '1', 0x04, 0x01, 0x00, 0x00, 0x00, 0x02, 0x00});
        assertThrows(CorruptReplayArtifactException.class, () -> new ReplayIndexReader().read(flag));

        // A point count that cannot fit the remaining bytes.
        Path count = temporaryDirectory.resolve("index-count.bin");
        Files.write(count, new byte[]{'R', 'F', 'I', '1', 0x04, 0x7f});
        assertThrows(CorruptReplayArtifactException.class, () -> new ReplayIndexReader().read(count));
    }

    @Test
    void nonCanonicalPointCountEncodingFailsAsCorruptArtifact() throws Exception {
        Path target = temporaryDirectory.resolve("index-noncanonical.bin");
        Files.write(target, new byte[]{'R', 'F', 'I', '1', 0x04, (byte) 0x81, 0x00});

        assertThrows(CorruptReplayArtifactException.class, () -> new ReplayIndexReader().read(target));
    }

    @Test
    void overflowingTenByteVarLongFailsAsCorruptArtifact() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        bytes.writeBytes(new byte[]{'R', 'F', 'I', '1', 0x04, 0x01});
        for (int index = 0; index < 9; index++) {
            bytes.write(0x80);
        }
        bytes.write(0x02);
        bytes.writeBytes(new byte[]{0x00, 0x00, 0x00, 0x00});
        Path target = temporaryDirectory.resolve("index-overflow.bin");
        Files.write(target, bytes.toByteArray());

        assertThrows(CorruptReplayArtifactException.class, () -> new ReplayIndexReader().read(target));
    }

    private static SegmentWindow window(long start, long end) {
        return new SegmentWindow(start, end, 1L);
    }
}
