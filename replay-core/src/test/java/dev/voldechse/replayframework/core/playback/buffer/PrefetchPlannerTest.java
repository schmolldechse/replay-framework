package dev.voldechse.replayframework.core.playback.buffer;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.voldechse.replayframework.api.playback.PlaybackBufferOptions;
import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.core.reading.cache.SegmentCache.SegmentRef;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

class PrefetchPlannerTest {

    private static final long SECOND = TestSegments.SECOND;
    private static final List<SegmentRef> SEGMENTS = TestSegments.everyOtherSecond(6);

    @Test
    void loadsWhatIsPlayedAndWhatFollowsWithinTheWindow() {
        assertEquals(List.of(1, 2), plan(2L * SECOND, PlaybackSpeed.NORMAL));
        assertEquals(List.of(1, 2, 3, 4, 5), plan(2L * SECOND, PlaybackSpeed.QUADRUPLE));
        assertEquals(List.of(1), plan(2L * SECOND, PlaybackSpeed.QUARTER));
    }

    @Test
    void inQuietTimeTheLastSegmentBeforeItIsTheFirst() {
        assertEquals(List.of(1, 2), plan(3_500_000_000L, PlaybackSpeed.HALF));
        assertEquals(List.of(5), plan(20L * SECOND, PlaybackSpeed.NORMAL), "the last one reaches to the end");
    }

    private static List<Integer> plan(long positionNanos, PlaybackSpeed speed) {
        return PrefetchPlanner.plan(positionNanos, speed, SEGMENTS, PlaybackBufferOptions.builder()
                .preloadAhead(Duration.ofSeconds(3L))
                .build()).stream().map(SegmentRef::ordinal).toList();
    }
}
