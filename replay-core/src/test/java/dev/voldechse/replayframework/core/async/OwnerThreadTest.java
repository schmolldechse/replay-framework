package dev.voldechse.replayframework.core.async;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(20)
class OwnerThreadTest {

    private final OwnerThread owner = new OwnerThread("test-owner", Thread::startVirtualThread);

    @Test
    void runsAllWorkOnOneThreadInTheOrderItWasHandedOver() throws Exception {
        List<Integer> order = new ArrayList<>();
        CompletableFuture<Thread> first = new CompletableFuture<>();
        CompletableFuture<Thread> last = new CompletableFuture<>();

        owner.execute(() -> first.complete(Thread.currentThread()));
        for (int number = 0; number < 1_000; number++) {
            int next = number;
            owner.execute(() -> order.add(next));
        }
        owner.execute(() -> last.complete(Thread.currentThread()));

        assertSame(first.get(), last.get());
        assertEquals(java.util.stream.IntStream.range(0, 1_000).boxed().toList(), order);
        owner.execute(owner::end);
    }

    @Test
    void looksAgainAsSoonAsAPassAsksForIt() throws Exception {
        AtomicInteger passes = new AtomicInteger();
        CountDownLatch many = new CountDownLatch(20);
        owner.bind(() -> {
            many.countDown();
            return passes.incrementAndGet() < 20 ? Duration.ofMillis(1).toNanos() : Owner.IDLE;
        }, failure -> {
        });

        owner.execute(() -> {
        });

        assertTrue(many.await(10, TimeUnit.SECONDS));
        Thread.sleep(50);
        assertEquals(20, passes.get(), "an idle owner looks only when there is new work");
        owner.execute(owner::end);
    }

    @Test
    void whatRanElsewhereComesBackToTheOwner() throws Exception {
        CompletableFuture<Thread> owning = new CompletableFuture<>();
        CompletableFuture<Thread> working = new CompletableFuture<>();
        CompletableFuture<Thread> returned = new CompletableFuture<>();
        CompletableFuture<Throwable> failure = new CompletableFuture<>();
        owner.execute(() -> owning.complete(Thread.currentThread()));

        owner.elsewhere(Thread::currentThread, (thread, ignored) -> {
            working.complete(thread);
            returned.complete(Thread.currentThread());
        });
        owner.elsewhere(() -> {
            throw new java.io.IOException("away");
        }, (ignored, cause) -> failure.complete(cause));

        assertSame(owning.get(), returned.get());
        assertTrue(working.get() != owning.get());
        assertInstanceOf(java.io.IOException.class, failure.get());
        owner.execute(owner::end);
    }

    @Test
    void aFailureIsReportedAndTheOwnerGoesOn() throws Exception {
        CompletableFuture<Throwable> reported = new CompletableFuture<>();
        CompletableFuture<String> later = new CompletableFuture<>();
        owner.bind(() -> Owner.IDLE, reported::complete);

        owner.execute(() -> {
            throw new IllegalStateException("broken");
        });
        owner.execute(() -> later.complete("still there"));

        assertEquals("broken", reported.get().getMessage());
        assertEquals("still there", later.get());
        owner.execute(owner::end);
    }

    @Test
    void anEndedOwnerInterruptsWhatRunsElsewhereAndStillAnswers() throws Exception {
        CountDownLatch begun = new CountDownLatch(1);
        CompletableFuture<Throwable> interrupted = new CompletableFuture<>();
        owner.elsewhere(() -> {
            begun.countDown();
            Thread.sleep(Duration.ofMinutes(1));
            return null;
        }, (ignored, failure) -> interrupted.complete(failure));
        assertTrue(begun.await(10, TimeUnit.SECONDS));

        owner.execute(owner::end);

        assertInstanceOf(InterruptedException.class, interrupted.get());
        CompletableFuture<String> answer = new CompletableFuture<>();
        owner.execute(() -> answer.complete("over"));
        assertEquals("over", answer.get());
    }
}
