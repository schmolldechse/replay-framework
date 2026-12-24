package dev.voldechse.replayframework.core.async;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Work that is repeated in the background until it is closed, each on a
 * virtual thread of its own.
 */
public final class Periodic implements AutoCloseable {
    private static final System.Logger LOGGER = System.getLogger(Periodic.class.getName());

    private final List<Thread> threads = new ArrayList<>();
    private volatile boolean closed;

    /**
     * Repeats work. A run that fails is logged and does not end it.
     *
     * @param name what the work is, for its thread and the log
     * @param first the pause before the first run
     * @param pause the pause after each run
     * @param work the work, it may block
     */
    public synchronized void every(String name, Duration first, Duration pause, Runnable work) {
        if (closed) {
            return;
        }
        threads.add(Thread.ofVirtual().name("replay-" + name.replace(' ', '-')).start(() -> {
            try {
                Thread.sleep(first);
                while (!closed) {
                    try {
                        work.run();
                    } catch (RuntimeException failure) {
                        if (!closed) {
                            LOGGER.log(System.Logger.Level.WARNING, "periodic " + name + " failed", failure);
                        }
                    }
                    Thread.sleep(pause);
                }
            } catch (InterruptedException ended) {
                // Closed.
            }
        }));
    }

    /** Ends the repetition. A run that is under way is interrupted. */
    @Override
    public synchronized void close() {
        closed = true;
        threads.forEach(Thread::interrupt);
        threads.clear();
    }
}
