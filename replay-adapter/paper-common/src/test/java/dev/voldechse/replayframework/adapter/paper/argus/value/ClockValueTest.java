package dev.voldechse.replayframework.adapter.paper.argus.value;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ClockValueTest {

    private final ClockValue<String> clocks = new ClockValue<>() {
        @Override
        public Reading<String> read() {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<Object> packets(Reading<String> reading) {
            return List.of();
        }
    };

    @Test
    void runningClockIsWrittenOncePerSecond() {
        assertFalse(clocks.changed(reading(100, 6_000, 1), reading(119, 6_019, 1)));
        assertTrue(clocks.changed(reading(100, 6_000, 1), reading(120, 6_020, 1)));
    }

    @Test
    void setClockIsWrittenAtOnce() {
        assertTrue(clocks.changed(reading(100, 6_000, 1), reading(101, 13_000, 1)));
        assertTrue(clocks.changed(reading(100, 6_000, 1), reading(101, 1_000, 1)));
    }

    @Test
    void changedRateIsWrittenAtOnce() {
        assertTrue(clocks.changed(reading(100, 6_000, 1), reading(101, 6_001, 0)));
    }

    @Test
    void standingClockIsNotMistakenForAJump() {
        assertFalse(clocks.changed(reading(100, 6_000, 0), reading(110, 6_000, 0)));
        assertTrue(clocks.changed(reading(100, 6_000, 0), reading(110, 6_005, 0)));
    }

    @Test
    void fasterClockRunsOnWithoutBeingWritten() {
        assertFalse(clocks.changed(reading(100, 6_000, 4), reading(110, 6_040, 4)));
    }

    private static ClockValue.Reading<String> reading(long gameTime, long totalTicks, float rate) {
        return new ClockValue.Reading<>(gameTime, Map.of("overworld", new ClockValue.Clock(totalTicks, 0.0F, rate)));
    }
}
