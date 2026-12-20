package dev.voldechse.replayframework.core.playback;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.voldechse.replayframework.core.playback.cache.SegmentCache;
import dev.voldechse.replayframework.format.CorruptReplayArtifactException;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import dev.voldechse.replayframework.format.index.ReplayIndex;
import dev.voldechse.replayframework.format.index.SeekPoint;
import dev.voldechse.replayframework.format.index.SegmentWindow;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.track.TrackId;
import dev.voldechse.replayframework.format.track.TrackSpec;
import java.util.List;
import java.util.concurrent.CompletionException;
import org.junit.jupiter.api.Test;

final class TrackOpenerSegmentRefsTest {

    private static final SeekPoint START = new SeekPoint(0L, 0, 0, 0L, true);

    @Test
    void segmentWindowsComeFromTheIndexNotFromItsBarriers() {
        ReplayManifest manifest = manifest(100L, 2, BarrierTimeline.ofTimes(List.of(0L, 30L, 40L)));
        ReplayIndex index = ReplayIndex.of(
                List.of(START, new SeekPoint(30L, 1, 0, 20L, false), new SeekPoint(40L, 2, 1, 0L, false)),
                List.of(new SegmentWindow(10L, 25L, 3L), new SegmentWindow(40L, 50L, 2L)));

        List<SegmentCache.SegmentRef> segments =
                TrackOpener.buildSegmentRefs(manifest, TrackSpec.global(new TrackId(0)), index);

        assertEquals(2, segments.size());
        assertEquals(10L, segments.get(0).startNanos());
        assertEquals(25L, segments.get(0).endNanos());
        assertEquals(40L, segments.get(1).startNanos());
        assertEquals(50L, segments.get(1).endNanos());
    }

    @Test
    void aTrackWithoutSegmentsHasNoRefs() {
        assertEquals(List.of(), TrackOpener.buildSegmentRefs(
                manifest(100L, 0), TrackSpec.global(new TrackId(0)), ReplayIndex.of(List.of(START), List.of())));
    }

    @Test
    void rejectsAnIndexAndManifestThatDisagreeOnTheSegments() {
        ReplayIndex index = ReplayIndex.of(List.of(START), List.of(new SegmentWindow(0L, 10L, 1L)));

        assertCorrupt(
                () -> TrackOpener.buildSegmentRefs(manifest(100L, 2), TrackSpec.global(new TrackId(0)), index));
        assertCorrupt(
                () -> TrackOpener.buildSegmentRefs(manifest(100L, 0), TrackSpec.global(new TrackId(0)), index));
    }

    @Test
    void rejectsAWindowBeyondTheReplayDuration() {
        ReplayIndex index = ReplayIndex.of(List.of(START), List.of(new SegmentWindow(0L, 200L, 1L)));

        assertCorrupt(
                () -> TrackOpener.buildSegmentRefs(manifest(100L, 1), TrackSpec.global(new TrackId(0)), index));
    }

    @Test
    void rejectsAnIndexThatDiffersFromTheSharedBarrierTimeline() {
        ReplayIndex index = ReplayIndex.of(List.of(START, new SeekPoint(30L, 1, 0, 0L, false)), List.of());

        assertCorrupt(() -> TrackOpener.buildSegmentRefs(
                manifest(100L, 0), TrackSpec.global(new TrackId(0)), index));
        assertCorrupt(() -> TrackOpener.buildSegmentRefs(
                manifest(100L, 0, BarrierTimeline.ofTimes(List.of(0L, 25L))),
                TrackSpec.global(new TrackId(0)), index));
    }

    private static void assertCorrupt(org.junit.jupiter.api.function.Executable action) {
        CompletionException failure = assertThrows(CompletionException.class, action);
        assertInstanceOf(CorruptReplayArtifactException.class, failure.getCause());
    }

    private static ReplayManifest manifest(long durationNanos, int segmentCount) {
        return manifest(durationNanos, segmentCount, BarrierTimeline.ofTimes(List.of(0L)));
    }

    private static ReplayManifest manifest(long durationNanos, int segmentCount, BarrierTimeline barriers) {
        return ReplayManifest.of(
                "11111111-1111-1111-1111-111111111111",
                "paper-test",
                1,
                "test-registry",
                1,
                durationNanos,
                barriers,
                List.of(TrackSpec.global(new TrackId(0))),
                java.util.stream.Stream.concat(
                        java.util.stream.IntStream.range(0, segmentCount)
                                .mapToObj(TrackOpenerSegmentRefsTest::segmentArtifact),
                        java.util.stream.Stream.of(new ReplayManifest.ArtifactFile(
                                ReplayManifest.ArtifactType.INDEX, "tracks/0/index.bin", 1L, "0".repeat(64))))
                        .toList());
    }

    private static ReplayManifest.ArtifactFile segmentArtifact(int ordinal) {
        return new ReplayManifest.ArtifactFile(
                ReplayManifest.ArtifactType.SEGMENT,
                "tracks/0/segments/" + String.format("%08d", ordinal) + ".segment",
                1L,
                "0".repeat(64));
    }
}
