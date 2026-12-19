package dev.voldechse.replayframework.core.playback;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

/** The clock is read by the scheduler thread while the timeline changes it. */
class PlaybackClockTest {

    private static final long SECOND = 1_000_000_000L;

    @Test
    void aStateIsReadOnceAndStaysTheSame() {
        AtomicLong now = new AtomicLong();
        PlaybackClock clock = new PlaybackClock(60L * SECOND, PlaybackSpeed.NORMAL, now::get);
        clock.play(0L);

        PlaybackClock.State before = clock.state();
        clock.setSpeed(PlaybackSpeed.QUADRUPLE, SECOND);

        assertEquals(PlaybackSpeed.NORMAL, before.speed());
        assertEquals(2L * SECOND, before.positionNanos(2L * SECOND));
        assertEquals(SECOND + 4L * SECOND, clock.state().positionNanos(2L * SECOND));
        assertFalse(before == clock.state());
    }

    @Test
    void anUnchangedClockPublishesTheSameStateToEveryReader() {
        PlaybackClock clock = new PlaybackClock(60L * SECOND, PlaybackSpeed.NORMAL, () -> 0L);

        assertSame(clock.state(), clock.state());
    }

    @Test
    void changesAreKeptAtTheEndOfTheReplay() {
        PlaybackClock clock = new PlaybackClock(10L * SECOND, PlaybackSpeed.DOUBLE, () -> 0L);
        clock.play(0L);

        assertEquals(10L * SECOND, clock.state().positionNanos(100L * SECOND));
        clock.seekTo(10L * SECOND, 0L);
        assertFalse(clock.playing());
    }

    @Test
    void aReaderNeverSeesANewPositionWithTheOldTimeBase() throws Exception {
        AtomicLong now = new AtomicLong();
        PlaybackClock clock = new PlaybackClock(Long.MAX_VALUE / 8L, PlaybackSpeed.NORMAL, now::get);
        Object lock = new Object();
        clock.play(0L);
        AtomicBoolean stop = new AtomicBoolean();
        AtomicLong backwards = new AtomicLong();
        AtomicLong reads = new AtomicLong();
        Thread writer = new Thread(() -> {
            PlaybackSpeed[] speeds = PlaybackSpeed.values();
            long time = 0L;
            int next = 0;
            while (!stop.get()) {
                time += 1_000_000L;
                now.set(time);
                synchronized (lock) {
                    clock.setSpeed(speeds[next++ % speeds.length], time);
                }
            }
        });
        Thread reader = new Thread(() -> {
            long last = 0L;
            while (!stop.get()) {
                // The time is read first: a state published afterwards is newer than it.
                long time = now.get();
                long position = clock.state().positionNanos(time);
                reads.incrementAndGet();
                // Only the speed changes, so the position never moves back.
                if (position < last) {
                    backwards.incrementAndGet();
                }
                last = Math.max(last, position);
            }
        });
        writer.start();
        reader.start();
        Thread.sleep(1_500L);
        stop.set(true);
        writer.join();
        reader.join();

        assertTrue(reads.get() > 0L);
        assertEquals(0L, backwards.get());
    }
}
