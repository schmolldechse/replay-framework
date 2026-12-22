package dev.voldechse.replayframework.core.async;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** Blocking work on several items at once. */
public final class Parallel {

    private Parallel() {
    }

    /**
     * Applies work to every item, on at most as many threads as allowed, and
     * returns once all of them are done. After a failure nothing new is begun.
     *
     * @param items the items
     * @param limit how many are worked on at once
     * @param work the blocking work
     * @return the results in the order of the items
     */
    public static <T, R> List<R> map(List<T> items, int limit, Work<T, R> work) throws IOException {
        List<R> results = new ArrayList<>(Collections.nCopies(items.size(), null));
        AtomicInteger next = new AtomicInteger();
        AtomicReference<Throwable> failed = new AtomicReference<>();
        Runnable worker = () -> {
            for (int index = next.getAndIncrement();
                    failed.get() == null && index < items.size();
                    index = next.getAndIncrement()) {
                try {
                    results.set(index, work.apply(items.get(index)));
                } catch (Throwable failure) {
                    failed.compareAndSet(null, failure);
                }
            }
        };
        List<Thread> threads = new ArrayList<>();
        for (int count = 0; count < Math.min(limit, items.size()); count++) {
            threads.add(Thread.startVirtualThread(worker));
        }
        if (interruptedWhileJoining(threads)) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("interrupted while waiting for parallel work");
        }
        if (failed.get() != null) {
            throw Background.rethrow(failed.get());
        }
        return results;
    }

    /** Waits for all threads; an interrupt of the caller is passed on to them, and they are waited for still. */
    private static boolean interruptedWhileJoining(List<Thread> threads) {
        boolean interrupted = false;
        for (Thread thread : threads) {
            while (thread.isAlive()) {
                try {
                    thread.join();
                } catch (InterruptedException ended) {
                    interrupted = true;
                    threads.forEach(Thread::interrupt);
                }
            }
        }
        return interrupted;
    }

    /** Blocking work on one item. */
    @FunctionalInterface
    public interface Work<T, R> {
        R apply(T item) throws IOException;
    }
}
