package dev.voldechse.replayframework.core.recording.writer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.capture.Coverage;
import dev.voldechse.replayframework.adapter.checkpoint.BarrierCheckpointRequest;
import dev.voldechse.replayframework.adapter.checkpoint.BarrierCheckpointResult;
import dev.voldechse.replayframework.adapter.checkpoint.CheckpointEncoder;
import dev.voldechse.replayframework.api.recording.ChunkLoadingPolicy;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;

final class CheckpointSchedulerTest {

    @Test
    void requestsOnePeriodicCheckpointAtTheFirstReachedInterval() {
        CheckpointScheduler scheduler = scheduler(Duration.ofNanos(10));
        scheduler.first();
        scheduler.markWritten(0, 0L, 1L);

        assertTrue(scheduler.dueForElapsed(9L, 2L).isEmpty());
        assertTrue(scheduler.dueForElapsed(10L, 2L).isPresent());
        assertTrue(scheduler.dueForElapsed(10L, 2L).isEmpty(), "the barrier is pending");
    }

    @Test
    void numbersTheFirstCheckpointZeroAndThenCountsUp() {
        CheckpointScheduler scheduler = scheduler(Duration.ofNanos(10));
        assertEquals(0, scheduler.nextOrdinal());

        scheduler.markWritten(0, 0L, 1L);
        assertEquals(1, scheduler.nextOrdinal());

        scheduler.markWritten(1, 10L, 2L);
        assertEquals(2, scheduler.nextOrdinal());
        assertThrows(IllegalArgumentException.class, () -> scheduler.markWritten(5, 20L, 3L));
    }

    @Test
    void acceptsAnActualCapturePointAfterThePendingTrigger() {
        CheckpointScheduler scheduler = scheduler(Duration.ofNanos(10));
        scheduler.markWritten(0, 0L, 1L);
        assertTrue(scheduler.dueForElapsed(10L, 2L).isPresent());

        scheduler.markWritten(1, 15L, 3L);

        assertEquals(2, scheduler.nextOrdinal());
        assertTrue(scheduler.dueForElapsed(19L, 3L).isEmpty());
        assertTrue(scheduler.dueForElapsed(20L, 4L).isPresent());
    }

    @Test
    void refusesABarrierThatPrecedesItsTrigger() {
        CheckpointScheduler scheduler = scheduler(Duration.ofNanos(10));
        scheduler.markWritten(0, 0L, 1L);
        assertTrue(scheduler.dueForElapsed(10L, 2L).isPresent());

        assertThrows(IllegalArgumentException.class, () -> scheduler.markWritten(1, 9L, 2L));
    }

    static CheckpointScheduler scheduler(Duration interval) {
        CheckpointEncoder encoder = new CheckpointEncoder() {
            @Override
            public java.util.concurrent.CompletionStage<BarrierCheckpointResult> capture(
                    BarrierCheckpointRequest request) {
                return CompletableFuture.completedFuture(null);
            }
        };
        return new CheckpointScheduler(
                interval,
                encoder,
                () -> new BarrierCheckpointRequest(
                        Coverage.NOTHING, ChunkLoadingPolicy.LOADED_ONLY, List.of()));
    }
}
