package dev.voldechse.replayframework.core.playback.buffer;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.voldechse.replayframework.api.playback.PlaybackBufferOptions;
import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.core.playback.cache.SegmentCache.SegmentRef;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

class PrefetchPlannerTest {

    private static final long SECOND = TestSegments.SECOND;
    private static final List<SegmentRef> SEGMENTS = TestSegments.everyOtherSecond(6);

    @Test
    void loadsWhatIsPlayedAndWhatFollowsWithinTheWindow() {
        assertEquals(List.of(1, 2), plan(2L * SECOND, PlaybackSpeed.NORMAL, 100L));
        assertEquals(List.of(1, 2, 3, 4, 5), plan(2L * SECOND, PlaybackSpeed.QUADRUPLE, 100L));
        assertEquals(List.of(1), plan(2L * SECOND, PlaybackSpeed.QUARTER, 100L));
    }

    @Test
    void inQuietTimeTheLastSegmentBeforeItIsTheFirst() {
        assertEquals(List.of(1, 2), plan(3_500_000_000L, PlaybackSpeed.HALF, 100L));
        assertEquals(List.of(5), plan(20L * SECOND, PlaybackSpeed.NORMAL, 100L), "the last one reaches to the end");
    }

    @Test
    void theDiskBudgetLimitsWhatIsLoadedAheadButNotWhatIsPlayed() {
        assertEquals(List.of(1, 2), plan(2L * SECOND, PlaybackSpeed.QUADRUPLE, 20L));
        assertEquals(List.of(1), plan(2L * SECOND, PlaybackSpeed.QUADRUPLE, 5L));
    }

    private static List<Integer> plan(long positionNanos, PlaybackSpeed speed, long diskBudgetBytes) {
        return PrefetchPlanner.plan(positionNanos, speed, SEGMENTS, PlaybackBufferOptions.builder()
                .preloadAhead(Duration.ofSeconds(3L))
                .diskBudgetBytes(diskBudgetBytes)
                .build()).stream().map(SegmentRef::ordinal).toList();
    }
}
