package dev.voldechse.replayframework.core.async;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * A virtual thread as an {@link Owner}. It starts with the first work it is
 * handed. Once it has ended nothing is owned any more, and work that still
 * arrives, such as a question to be answered, runs where it is handed over.
 */
public final class OwnerThread implements Owner {

    private final String name;
    private final Executor elsewhere;
    private final BlockingQueue<Runnable> waiting = new LinkedBlockingQueue<>();
    private final Set<Thread> busyElsewhere = ConcurrentHashMap.newKeySet();
    private final Object lifecycle = new Object();
    private boolean started;
    private boolean over;
    private LongSupplier pass = () -> IDLE;
    private Consumer<Throwable> failed = failure -> {
    };
    /** Belongs to the thread itself. */
    private boolean ending;

    /**
     * @param name the name of the thread
     * @param elsewhere runs what blocks, each on a thread of its own
     */
    public OwnerThread(String name, Executor elsewhere) {
        this.name = Objects.requireNonNull(name, "name");
        this.elsewhere = Objects.requireNonNull(elsewhere, "elsewhere");
    }

    @Override
    public void bind(LongSupplier pass, Consumer<Throwable> failed) {
        this.pass = Objects.requireNonNull(pass, "pass");
        this.failed = Objects.requireNonNull(failed, "failed");
    }

    @Override
    public void execute(Runnable work) {
        Objects.requireNonNull(work, "work");
        synchronized (lifecycle) {
            if (!over) {
                waiting.add(work);
                if (!started) {
                    started = true;
                    Thread.ofVirtual().name(name).start(this::run);
                }
                return;
            }
        }
        work.run();
    }

    @Override
    public <T> void elsewhere(Callable<T> work, BiConsumer<? super T, Throwable> then) {
        try {
            elsewhere.execute(() -> runElsewhere(work, then));
        } catch (RuntimeException rejected) {
            execute(() -> then.accept(null, rejected));
        }
    }

    private <T> void runElsewhere(Callable<T> work, BiConsumer<? super T, Throwable> then) {
        busyElsewhere.add(Thread.currentThread());
        try {
            T result = work.call();
            execute(() -> then.accept(result, null));
        } catch (Throwable failure) {
            execute(() -> then.accept(null, failure));
        } finally {
            busyElsewhere.remove(Thread.currentThread());
        }
    }

    @Override
    public void end() {
        ending = true;
    }

    private void run() {
        long pause = 0L;
        while (!ending) {
            try {
                Runnable work = pause == IDLE ? waiting.take() : waiting.poll(pause, TimeUnit.NANOSECONDS);
                if (work != null) {
                    work.run();
                }
                pause = ending ? IDLE : pass.getAsLong();
            } catch (Throwable failure) {
                failed.accept(failure);
                pause = 0L;
            }
        }
        busyElsewhere.forEach(Thread::interrupt);
        List<Runnable> unanswered = new ArrayList<>();
        synchronized (lifecycle) {
            over = true;
            waiting.drainTo(unanswered);
        }
        for (Runnable work : unanswered) {
            try {
                work.run();
            } catch (Throwable failure) {
                failed.accept(failure);
            }
        }
    }
}
