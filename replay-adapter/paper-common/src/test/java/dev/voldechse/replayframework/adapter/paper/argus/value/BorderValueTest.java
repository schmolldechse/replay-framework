package dev.voldechse.replayframework.adapter.paper.argus.value;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class BorderValueTest {

    private final BorderValue<String> border = new BorderValue<>() {
        @Override
        public Reading<String> read() {
            throw new UnsupportedOperationException();
        }
    };

    @Test
    void resizingBorderIsNotWrittenWhileItGoesOn() {
        assertFalse(border.changed(reading(100, 50, 200), reading(140, 50, 160)));
        assertFalse(border.changed(reading(100, 50, 20), reading(140, 50, 0)));
    }

    @Test
    void newTargetOrDurationIsWritten() {
        assertTrue(border.changed(reading(100, 50, 0), reading(101, 80, 0)));
        assertTrue(border.changed(reading(100, 50, 200), reading(101, 50, 600)));
        assertTrue(border.changed(reading(100, 50, 200), reading(101, 50, 20)));
    }

    private static BorderValue.Reading<String> reading(long gameTime, double target, long remaining) {
        return new BorderValue.Reading<>(gameTime, 0.0D, 0.0D, target, remaining, 29_999_984, 5, 300, "packet");
    }
}
