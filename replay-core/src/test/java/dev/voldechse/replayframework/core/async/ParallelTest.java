package dev.voldechse.replayframework.core.async;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class ParallelTest {

    @Test
    void keepsTheOrderOfTheItems() throws IOException {
        List<Integer> items = IntStream.range(0, 50).boxed().toList();

        assertEquals(items.stream().map(item -> "#" + item).toList(), Parallel.map(items, 4, item -> "#" + item));
        assertEquals(List.of(), Parallel.map(List.of(), 4, item -> item));
    }

    @Test
    void worksOnAsManyItemsAsAllowedAndNoMore() {
        // Nobody passes the barrier until four are at work at once.
        CyclicBarrier four = new CyclicBarrier(4);
        AtomicInteger working = new AtomicInteger();
        AtomicInteger most = new AtomicInteger();

        assertTimeoutPreemptively(Duration.ofSeconds(10), () -> Parallel.map(
                IntStream.range(0, 12).boxed().toList(), 4, item -> {
                    most.accumulateAndGet(working.incrementAndGet(), Math::max);
                    try {
                        four.await();
                        return item;
                    } catch (InterruptedException | BrokenBarrierException exception) {
                        throw new IOException(exception);
                    } finally {
                        working.decrementAndGet();
                    }
                }));

        assertEquals(4, most.get());
    }

    @Test
    void beginsNothingNewAfterAFailure() {
        List<Integer> begun = new ArrayList<>();
        IOException cause = new IOException("the third one");

        assertEquals(cause, assertThrows(IOException.class, () -> Parallel.map(List.of(1, 2, 3, 4, 5), 1, item -> {
            begun.add(item);
            if (item == 3) {
                throw cause;
            }
            return item;
        })));

        assertEquals(List.of(1, 2, 3), begun);
    }

    @Test
    void anInterruptEndsAllOfThem() throws InterruptedException {
        AtomicInteger ended = new AtomicInteger();
        List<Throwable> failure = new ArrayList<>();
        CyclicBarrier begun = new CyclicBarrier(4);
        Thread caller = Thread.startVirtualThread(() -> {
            try {
                Parallel.map(List.of(1, 2, 3), 3, item -> {
                    try {
                        begun.await();
                        Thread.sleep(Duration.ofMinutes(1));
                        return item;
                    } catch (InterruptedException interrupted) {
                        ended.incrementAndGet();
                        throw new InterruptedIOException();
                    } catch (BrokenBarrierException broken) {
                        throw new IOException(broken);
                    }
                });
            } catch (IOException interrupted) {
                failure.add(interrupted);
            }
        });
        assertTimeoutPreemptively(Duration.ofSeconds(10), () -> begun.await());

        caller.interrupt();

        assertTrue(caller.join(Duration.ofSeconds(10)));
        assertEquals(InterruptedIOException.class, failure.getFirst().getClass());
        assertEquals(3, ended.get());
    }
}
