package dev.voldechse.replayframework.core.playback.timeline;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import java.util.Map;
import org.junit.jupiter.api.Test;

class PlaybackClockTest {

    private static final long SECOND = 1_000_000_000L;

    @Test
    void aSpeedChangeKeepsThePosition() {
        PlaybackClock clock = PlaybackClock.atStart(20L * SECOND).started(0L);
        assertEquals(4L * SECOND, clock.positionAt(4L * SECOND));

        PlaybackClock faster = clock.at(PlaybackSpeed.QUADRUPLE, 4L * SECOND);

        assertEquals(4L * SECOND, faster.positionAt(4L * SECOND));
        assertEquals(6L * SECOND, faster.positionAt(4_500_000_000L));
        assertEquals(5L * SECOND, clock.positionAt(5L * SECOND), "the clock before the change goes on as it was");
    }

    @Test
    void everySpeedRunsAtItsRate() {
        Map.of(
                PlaybackSpeed.QUARTER, 500_000_000L,
                PlaybackSpeed.HALF, SECOND,
                PlaybackSpeed.NORMAL, 2L * SECOND,
                PlaybackSpeed.DOUBLE, 4L * SECOND,
                PlaybackSpeed.QUADRUPLE, 8L * SECOND).forEach((speed, expected) -> assertEquals(
                expected, PlaybackClock.atStart(20L * SECOND).at(speed, 0L).started(0L).positionAt(2L * SECOND)));
    }

    @Test
    void noPositionLiesOutsideTheReplay() {
        PlaybackClock clock = PlaybackClock.atStart(10L * SECOND).at(PlaybackSpeed.DOUBLE, 0L).started(0L);

        assertEquals(10L * SECOND, clock.positionAt(100L * SECOND));
        assertEquals(10L * SECOND, clock.positionAt(Long.MAX_VALUE));
        assertEquals(0L, clock.movedTo(-5L, 0L).positionAt(0L));
        assertEquals(10L * SECOND, clock.movedTo(11L * SECOND, 0L).positionAt(0L));
    }

    @Test
    void aStoppedClockStandsWhereItWas() {
        PlaybackClock clock = PlaybackClock.atStart(10L * SECOND).started(0L).stopped(3L * SECOND);

        assertEquals(3L * SECOND, clock.positionAt(8L * SECOND));
        assertEquals(4L * SECOND, clock.started(8L * SECOND).positionAt(9L * SECOND));
    }
}
