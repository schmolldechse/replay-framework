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
        assertTrue(BarrierTimeline.empty().isEmpty());
        assertTrue(BarrierTimeline.empty().seekFloor(Duration.ZERO).isEmpty());
    }

    @Test
    void derivesTheSameTimelineFromATrackIndex() {
        ReplayIndex index = ReplayIndex.of(List.of(
                new SeekPoint(0L, 0, 0, 0L, true),
                new SeekPoint(3_000L, 1, 0, 0L, false)), List.of());

        assertEquals(BarrierTimeline.ofTimes(List.of(0L, 3_000L)), BarrierTimeline.from(index));
    }

    @Test
    void rejectsWrongOrdinalsAndBackwardsTimes() {
        assertThrows(IllegalArgumentException.class, () -> BarrierTimeline.ofTimes(List.of(10L, 5L)));
        assertThrows(IllegalArgumentException.class, () -> BarrierTimeline.ofBarriers(List.of(
                new BarrierTimeline.Barrier(1, 0L))));
        assertThrows(IllegalArgumentException.class, () -> BarrierTimeline.ofBarriers(List.of(
                new BarrierTimeline.Barrier(0, 0L),
                new BarrierTimeline.Barrier(2, 10L))));
        assertThrows(IllegalArgumentException.class, () -> new BarrierTimeline.Barrier(0, -1L));
    }
}
