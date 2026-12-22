package dev.voldechse.replayframework.core.playback.buffer;

import dev.voldechse.replayframework.core.playback.cache.SegmentCache.SegmentRef;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import java.util.List;
import java.util.stream.IntStream;

/** Segments for tests, one second long each. */
final class TestSegments {

    static final long SECOND = 1_000_000_000L;

    private TestSegments() {
    }

    /** Segments that follow each other with a second of quiet time after each. */
    static List<SegmentRef> everyOtherSecond(int count) {
        return IntStream.range(0, count)
                .mapToObj(ordinal -> segment(ordinal, 2L * ordinal * SECOND, (2L * ordinal + 1L) * SECOND)).toList();
    }

    static SegmentRef segment(int ordinal, long startNanos, long endNanos) {
        return new SegmentRef(ordinal, new ReplayManifest.ArtifactFile(
                ReplayManifest.ArtifactType.SEGMENT, "tracks/0/segments/%08d.segment".formatted(ordinal),
                10L, "0".repeat(64)), startNanos, endNanos);
    }
}
