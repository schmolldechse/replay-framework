package dev.voldechse.replayframework.core.recording.writer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.capture.CapturedPacket;
import dev.voldechse.replayframework.adapter.capture.TestEvents;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalLong;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

final class SessionPacketQueueTest {

    private static final long OVERHEAD = SessionPacketQueue.ENTRY_OVERHEAD_BYTES;

    @Test
    void enqueueReservesBytesBeforePublishingEntry() throws InterruptedException {
        SessionPacketQueue queue = new SessionPacketQueue(OVERHEAD + 4L);
        CapturedPacket packet = packet(new byte[] {1, 2, 3});

        queue.enqueue(packet);

        assertEquals(OVERHEAD + 3L, queue.queuedBytes());
        assertSame(packet, queue.awaitNext().orElseThrow());
        assertEquals(0L, queue.queuedBytes());
    }

    @Test
    void emptyPayloadStillConsumesTheEntryOverhead() {
        SessionPacketQueue queue = new SessionPacketQueue(OVERHEAD);

        queue.enqueue(packet(new byte[0]));

        assertEquals(OVERHEAD, queue.queuedBytes());
        assertThrows(SessionPacketQueue.QueueOverflowException.class,
                () -> queue.enqueue(packet(new byte[0])));
    }

    @Test
    void overflowDoesNotPublishPacketOrChangeReservation() throws InterruptedException {
        SessionPacketQueue queue = new SessionPacketQueue(OVERHEAD + 2L);
        CapturedPacket packet = packet(new byte[] {1, 2, 3});

        assertThrows(SessionPacketQueue.QueueOverflowException.class, () -> queue.enqueue(packet));
        assertEquals(0L, queue.queuedBytes());

        queue.closeForEnqueue();
        assertTrue(queue.awaitNext().isEmpty());
    }

    @Test
    void closePreservesAlreadyQueuedEntriesAndRejectsNewEntries() throws InterruptedException {
        SessionPacketQueue queue = new SessionPacketQueue(2L * OVERHEAD + 3L);
        CapturedPacket first = packet(new byte[] {1});
        CapturedPacket second = packet(new byte[] {2, 3});
        queue.enqueue(first);
        queue.enqueue(second);

        queue.closeForEnqueue();

        assertThrows(IllegalStateException.class, () -> queue.enqueue(packet(new byte[] {4})));
        assertSame(first, queue.awaitNext().orElseThrow());
        assertSame(second, queue.awaitNext().orElseThrow());
        assertTrue(queue.awaitNext().isEmpty());
        assertTrue(queue.closed());
    }

    @Test
    void theEndIsWhenTheQueueClosedFirst() {
        AtomicLong clock = new AtomicLong(100L);
        SessionPacketQueue queue = new SessionPacketQueue(1024L, clock::get);
        queue.enqueue(packet(new byte[] {1}));
        assertEquals(OptionalLong.empty(), queue.end(), "it runs");

        clock.set(250L);
        queue.closeForEnqueue();
        clock.set(900L);
        queue.closeForEnqueue();

        assertEquals(OptionalLong.of(250L), queue.end(), "known before the queue has drained, and final");
    }

    /** The producer that got in last publishes its packet while the writer already looks for the end. */
    @Test
    void aPacketLetInWhileTheQueueClosesIsNotLost() throws Exception {
        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            for (int round = 0; round < 20_000; round++) {
                SessionPacketQueue queue = new SessionPacketQueue(1L << 30);
                Future<Integer> written = threads.submit(() -> {
                    int count = 0;
                    while (queue.awaitNext().isPresent()) {
                        count++;
                    }
                    return count;
                });
                Future<Integer> accepted = threads.submit(() -> {
                    for (int count = 0; ; count++) {
                        try {
                            queue.enqueue(packet(new byte[] {1}));
                        } catch (IllegalStateException closed) {
                            return count;
                        }
                    }
                });
                for (int spin = 0; spin < round % 500; spin++) {
                    Thread.onSpinWait();
                }
                queue.closeForEnqueue();
                assertEquals(accepted.get(), written.get(), "round " + round);
            }
        }
    }

    @Test
    void concurrentProducersNeverExceedByteLimit() throws Exception {
        long limit = 8L * (OVERHEAD + 1L);
        SessionPacketQueue queue = new SessionPacketQueue(limit);
        ExecutorService producers = Executors.newFixedThreadPool(4);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger accepted = new AtomicInteger();
        AtomicInteger overflowed = new AtomicInteger();
        AtomicLong maximumQueuedBytes = new AtomicLong();
        List<Runnable> jobs = new ArrayList<>();

        for (int producer = 0; producer < 4; producer++) {
            jobs.add(() -> {
                await(start);
                for (int index = 0; index < 20; index++) {
                    try {
                        queue.enqueue(packet(new byte[] {(byte) index}));
                        accepted.incrementAndGet();
                        maximumQueuedBytes.accumulateAndGet(queue.queuedBytes(), Math::max);
                    } catch (SessionPacketQueue.QueueOverflowException expected) {
                        overflowed.incrementAndGet();
                    }
                }
            });
        }

        jobs.forEach(producers::submit);
        start.countDown();
        producers.shutdown();
        assertTrue(producers.awaitTermination(10, TimeUnit.SECONDS));
        queue.closeForEnqueue();

        int drained = 0;
        while (queue.awaitNext().isPresent()) {
            drained++;
        }

        assertEquals(accepted.get(), drained);
        assertTrue(overflowed.get() > 0);
        assertTrue(maximumQueuedBytes.get() <= limit);
        assertEquals(0L, queue.queuedBytes());
    }

    private static CapturedPacket packet(byte[] payload) {
        return TestEvents.packet(10L, 1L, 0, 1, payload);
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError(interrupted);
        }
    }
}
