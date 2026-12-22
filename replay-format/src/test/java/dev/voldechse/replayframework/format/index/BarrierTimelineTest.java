package dev.voldechse.replayframework.format.index;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

class BarrierTimelineTest {

    @Test
    void assignsOrdinalsAndFindsTheFloorBarrier() {
        BarrierTimeline timeline = BarrierTimeline.ofTimes(List.of(0L, 5_000_000_000L, 10_000_000_000L));

        assertEquals(List.of(
                        new BarrierTimeline.Barrier(0, 0L),
                        new BarrierTimeline.Barrier(1, 5_000_000_000L),
                        new BarrierTimeline.Barrier(2, 10_000_000_000L)),
                timeline.barriers());
        assertEquals(new BarrierTimeline.Barrier(0, 0L),
                timeline.seekFloor(Duration.ofSeconds(4)).orElseThrow());
        assertEquals(new BarrierTimeline.Barrier(1, 5_000_000_000L),
                timeline.seekFloor(Duration.ofSeconds(5)).orElseThrow());
        assertEquals(new BarrierTimeline.Barrier(2, 10_000_000_000L),
                timeline.seekFloor(Duration.ofSeconds(30)).orElseThrow());
        assertEquals(10_000_000_000L, timeline.elapsedNanos(2));
        assertFalse(timeline.isEmpty());
        assertTrue(BarrierTimeline.ofTimes(List.of()).isEmpty());
        assertTrue(BarrierTimeline.ofTimes(List.of()).seekFloor(Duration.ZERO).isEmpty());
    }

    @Test
    void rejectsBackwardsAndNegativeTimes() {
        assertThrows(IllegalArgumentException.class, () -> BarrierTimeline.ofTimes(List.of(10L, 5L)));
        assertThrows(IllegalArgumentException.class, () -> BarrierTimeline.ofTimes(List.of(-1L)));
        assertThrows(IllegalArgumentException.class, () -> new BarrierTimeline.Barrier(0, -1L));
    }
}
